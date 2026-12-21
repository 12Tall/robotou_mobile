package com.termux.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.view.*;
import android.widget.OverScroller;
import android.widget.Magnifier;
import io.github.robotou.ssh.R;
import android.view.inputmethod.*;
import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import com.termux.terminal.TextStyle;
import java.util.Arrays;

/** One visible canvas. Background sessions keep only their bounded VT buffers. */
// Instantiated with a live buffer only. Never inflated from a layout.
@android.annotation.SuppressLint("ViewConstructor")
public final class TerminalPane extends View {
    public interface Listener {
        void write(byte[] bytes);
        void resize(int cols, int rows);
        void copy();
        void paste();
        void modifiersConsumed();
        default void bell(){}
        default void interaction(){}
        default void submit(String line){}
        default void choice(String line,String key){}
        default void preview(String target){}
        default void preview(String target,java.util.List<String> nearby){preview(target);}
    }

    public enum ScrollMode { AUTO, LOCAL, PAGES }
    private enum Route { HISTORY, MOUSE, PAGE }
    public static final class Buffer extends TerminalOutput {
        final Listener listener;
        final TerminalEmulator vt;
        private int top;
        private TerminalSelection selection;
        private int liveTop;
        private void finishSelection(){
            if(selection==null)return;
            selection=null;
            top=liveTop;
        }
        private ScrollMode mode=ScrollMode.AUTO;
        // Share the heap with up to eight terminals. A wide row also holds per-cell styles.
        static final int HISTORY=(int)Math.max(2000,Math.min(10000,Runtime.getRuntime().maxMemory()/8/4/1600));
        public Buffer(Listener listener) {
            this.listener=listener;
            vt=new TerminalEmulator(this,80,24,8,16,HISTORY,null);
        }
        public void refreshColors(int[] before){
            int[] colors=vt.mColors.mCurrentColors;
            for(int i=0;i<colors.length;i++)if(colors[i]==before[i])vt.mColors.reset(i);
        }
        public void append(byte[] bytes) {
            boolean alt=vt.isAlternateBufferActive();
            vt.append(bytes,bytes.length);
            int scrolled=vt.getScrollCounter();
            // Keep parsing output and answering terminal queries on the live screen.
            // The selection has a separate viewport and stable rows until dismissed.
            int follow=selection==null?top:liveTop;
            if(alt!=vt.isAlternateBufferActive())follow=0;
            else if(follow<0)follow=Math.max(-vt.getScreen().getActiveTranscriptRows(),follow-scrolled);
            if(selection==null)top=follow;
            else liveTop=follow;
            vt.clearScrollCounter();
        }
        public int cols(){return vt.mColumns;}
        public int rows(){return vt.mRows;}
        public String cursorLine(){
            if(vt.isAlternateBufferActive())return "";
            return vt.getSelectedText(0,vt.getCursorRow(),vt.mColumns-1,vt.getCursorRow());
        }
        public String text(){return vt.getScreen().getTranscriptText();}
        public java.util.List<String> recentTargets(){
            int start=Math.max(-vt.getScreen().getActiveTranscriptRows(),rows()-500);
            return targets(start,rows()-1);
        }
        private java.util.List<String> targets(int start,int last){
            if(start>-vt.getScreen().getActiveTranscriptRows()){
                while(start<rows()&&vt.getScreen().getLineWrap(start-1))start++;
            }
            java.util.Set<String> targets=new java.util.LinkedHashSet<>();
            while(last>=start&&last<rows()-1&&vt.getScreen().getLineWrap(last))last--;
            for(int end=last;end>=start&&targets.size()<50;){
                int first=end;
                while(first>start&&vt.getScreen().getLineWrap(first-1))first--;
                targets.addAll(PreviewTarget.recent(vt.getSelectedText(0,first,cols()-1,end)));
                for(int y=first;y<=end&&targets.size()<50;y++)for(int x=0;x<cols()&&targets.size()<50;x++){
                    String link=vt.linkAt(y,x);
                    if(link!=null)targets.add(link);
                }
                end=first-1;
            }
            return new java.util.ArrayList<>(targets).subList(0,Math.min(50,targets.size()));
        }
        public void paste(String value){listener.interaction();vt.paste(value);}
        @Override public void write(byte[] bytes,int offset,int length) {
            listener.write(Arrays.copyOfRange(bytes,offset,offset+length));
        }
        @Override public void onBell(){listener.bell();}
        @Override public void onColorsChanged(){}
        @Override public void titleChanged(String old,String current){}
        // Do not let escape sequences on a remote host access the system clipboard.
        @Override public void onCopyTextToClipboard(String text){}
        @Override public void onPasteTextFromClipboard(){}
    }

    private final Buffer buffer;
    private final android.graphics.Paint thumb=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector gestures;
    private final OverScroller fling;
    private Route drag;
    private int lastFling;
    private boolean multi,trackedTap;
    private ActionMode selectionMenu;
    private static final int SELECT_LINES=1;
    private Magnifier magnifier;
    private float dragX,dragY;
    private boolean edgePending;
    private final Runnable edgeScroll=new Runnable(){
        @Override public void run(){
            edgePending=false;
            if(!selecting||!dragged||buffer.selection==null)return;
            float band=Math.min(getHeight()/4f,32*getResources().getDisplayMetrics().density);
            float depth=dragY<band?dragY-band:Math.max(0,dragY-getHeight()+band);
            if(depth==0||band==0)return;
            int before=buffer.top;
            localPixels((depth<0?-1:1)*renderer.mFontLineSpacing);
            if(buffer.top==before)return;
            extendSelection();
            edgePending=true;
            postDelayed(this,Math.max(34,145-(int)(110*Math.abs(depth)/band)));
        }
    };
    private boolean selecting,adjustingStart,dragged;
    private float downX,downY,handleDx,handleDy;
    private int tapRow,tapCol;
    private String tapLine,tapTarget;
    private final ScaleGestureDetector zoom;
    private TerminalRenderer renderer;
    private float font,dy;
    private int inset; // Pixels scrolled past the first visible history row.
    private boolean ctrl,shift,alt;

    public TerminalPane(Context c,Buffer buffer) {
        super(c);
        this.buffer=buffer;
        fling=new OverScroller(c);
        setFocusableInTouchMode(true);
        setBackgroundColor(buffer.vt.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]);
        thumb.setColor(0xcc7de1bf);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        font=c.getSharedPreferences("display",0).getFloat("font",14);
        renderer=makeRenderer();
        zoom=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector detector) {
                font=Math.max(9f,Math.min(26f,font*detector.getScaleFactor()));
                if (px()!=renderer.mTextSize) {renderer=makeRenderer();fit();}
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector detector) {
                c.getSharedPreferences("display",0).edit().putFloat("font",font).apply();
            }
        });
        gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){
                boolean moving=!fling.isFinished();
                fling.forceFinished(true);dy=0;multi=false;drag=route();
                tapCol=column(e);tapRow=row(e);
                trackedTap=buffer.vt.isMouseTrackingActive();
                tapLine=moving?null:liveLine(tapRow,tapCol);
                tapTarget=moving?null:targetAt(tapRow,tapCol);
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(multi||retired||zoom.isInProgress())return true;
                String line=tapLine;tapLine=null;
                if(tapTarget!=null){
                    if(trackedTap==buffer.vt.isMouseTrackingActive()&&tapTarget.equals(targetAt(tapRow,tapCol))){
                        if(PreviewTarget.placeholder(tapTarget)){
                            int y=buffer.top+tapRow-1;
                            buffer.listener.preview(tapTarget,buffer.targets(Math.max(-historyRows(),y-4),
                                    Math.min(buffer.rows()-1,y+4)));
                        }else buffer.listener.preview(tapTarget);
                    }
                    return true;
                }
                if(line==null)return performClick();
                if(!line.equals(liveLine(tapRow,tapCol))||trackedTap!=buffer.vt.isMouseTrackingActive())return true;
                if(trackedTap){
                    buffer.listener.interaction();
                    buffer.vt.sendMouseEvent(TerminalEmulator.MOUSE_LEFT_BUTTON,tapCol,tapRow,true);
                    buffer.vt.sendMouseEvent(TerminalEmulator.MOUSE_LEFT_BUTTON,tapCol,tapRow,false);
                    // Dispatch the click before IME resize changes the remote cell coordinates.
                    return performClick();
                }
                String key=PromptChoice.key(line,tapCol-1);
                if(key==null)return performClick();
                buffer.listener.choice(line,key);
                return true;
            }
            @Override public void onLongPress(MotionEvent e){
                if(!multi&&!retired&&!zoom.isInProgress())beginSelection(e);
            }
            @Override public boolean onScroll(MotionEvent e,MotionEvent next,float x,float y){
                if(multi||zoom.isInProgress()||retired||drag!=route())return true;
                // Finger down reveals older messages, as on a local scroll view.
                float line=renderer.mFontLineSpacing;
                float step=switch(drag){
                    case PAGE -> Math.max(line,Math.min(line*6,getHeight()/3f));
                    case MOUSE -> line*2;
                    case HISTORY -> line;
                };
                if(drag==Route.HISTORY){
                    dy+=y;
                    int pixels=(int)dy;
                    dy-=pixels;
                    if(pixels!=0)localPixels(pixels);
                    return true;
                }
                dy+=y;
                int steps=(int)(dy/step);
                dy-=steps*step;
                if(steps!=0){
                    scroll(drag,steps,e==null?next:e);
                    if(drag==Route.PAGE)drag=null; // One page per swipe, even on tall screens.
                }
                return true;
            }
            @Override public boolean onFling(MotionEvent start,MotionEvent end,float vx,float vy){
                if(multi||retired||drag!=Route.HISTORY||route()!=drag||Math.abs(vy)<Math.abs(vx))return false;
                int height=renderer.mFontLineSpacing;
                lastFling=0;
                fling.fling(0,0,0,(int)-vy,0,0,(-historyRows()-buffer.top)*height-offset(),-buffer.top*height-offset());
                postInvalidateOnAnimation();return true;
            }
        });
        // A quick second tap (e.g. after Cancel) is a new click, not a zoom gesture.
        gestures.setOnDoubleTapListener(null);
    }
    public String selectedText(){
        return buffer.selection==null?null:buffer.selection.text();
    }
    public boolean clearSelection(){
        if(buffer.selection==null&&selectionMenu==null)return false;
        endDrag();
        buffer.finishSelection();
        if(selectionMenu!=null)selectionMenu.finish();
        invalidate();
        return true;
    }
    private int cellX(float x){
        return Math.max(0,Math.min(buffer.cols()-1,(int)(x/renderer.mFontWidth)));
    }
    private int cellY(float y){
        int row=(int)Math.floor((y+offset()-renderer.mFontLineSpacingAndAscent)/renderer.mFontLineSpacing);
        return Math.max(-historyRows(),Math.min(buffer.rows()-1,buffer.top+row));
    }
    private float edgeX(boolean start){
        TerminalSelection range=buffer.selection;
        return (start?range.firstColumn():range.lastColumn()+1)*renderer.mFontWidth;
    }
    private float edgeY(boolean start){
        TerminalSelection range=buffer.selection;
        int row=start?range.firstRow():range.lastRow()+1;
        return (row-buffer.top)*renderer.mFontLineSpacing+renderer.mFontLineSpacingAndAscent-offset();
    }
    private float handleY(boolean start){
        float radius=7*getResources().getDisplayMetrics().density;
        return Math.max(radius,Math.min(getHeight()-radius,edgeY(start)+(start?-radius:radius)));
    }
    private void drawHandle(Canvas canvas,boolean start){
        float x=edgeX(start),y=edgeY(start),radius=7*getResources().getDisplayMetrics().density;
        if(y<0||y>getHeight())return;
        float other=y+(start?1:-1)*renderer.mFontLineSpacing;
        canvas.drawRect(x-radius/6,Math.min(y,other),x+radius/6,Math.max(y,other),thumb);
        canvas.drawCircle(x,handleY(start),radius,thumb);
    }
    private void beginSelection(MotionEvent e){
        // Route the rest of this gesture locally, including the eventual finger lift.
        MotionEvent cancel=MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        gestures.onTouchEvent(cancel);zoom.onTouchEvent(cancel);cancel.recycle();
        tapLine=tapTarget=null;drag=null;
        downX=e.getX();downY=e.getY();
        handleDx=handleDy=0;
        selecting=true;dragged=false;
        buffer.liveTop=buffer.top;
        buffer.selection=new TerminalSelection(buffer.vt.getScreen(),buffer.cols(),buffer.rows(),cellX(downX),cellY(downY));
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }
    private void showSelectionMenu(){
        if(selectionMenu!=null){
            selectionMenu.invalidateContentRect();
            selectionMenu.hide(0);
            return;
        }
        selectionMenu=startActionMode(new ActionMode.Callback2(){
            @Override public boolean onCreateActionMode(ActionMode mode,Menu menu){
                menu.add(Menu.NONE,android.R.id.copy,0,android.R.string.copy)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                menu.add(Menu.NONE,SELECT_LINES,1,R.string.select_line)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                return true;
            }
            @Override public boolean onPrepareActionMode(ActionMode mode,Menu menu){return false;}
            @Override public void onGetContentRect(ActionMode mode,View view,android.graphics.Rect out){
                if(buffer.selection==null)return;
                int top=(int)Math.max(0,edgeY(true)),bottom=(int)Math.min(getHeight(),edgeY(false));
                boolean single=buffer.selection.firstRow()==buffer.selection.lastRow();
                out.set(single?(int)edgeX(true):0,top,single?(int)edgeX(false):getWidth(),bottom);
            }
            @Override public boolean onActionItemClicked(ActionMode mode,MenuItem item){
                if(buffer.selection==null)return false;
                if(item.getItemId()==SELECT_LINES){
                    buffer.selection.selectLines();
                    mode.invalidateContentRect();
                    invalidate();
                }else buffer.listener.copy();
                return true;
            }
            @Override public void onDestroyActionMode(ActionMode mode){
                endDrag();selectionMenu=null;buffer.finishSelection();invalidate();
            }
        },ActionMode.TYPE_FLOATING);
    }
    private void endDrag(){
        removeCallbacks(edgeScroll);edgePending=false;
        if(magnifier!=null){magnifier.dismiss();magnifier=null;}
    }
    @SuppressWarnings("deprecation") // Android 9 exposes only the original constructor.
    private void extendSelection(){
        float x=Math.max(0,Math.min(getWidth()-1,dragX+handleDx));
        float y=Math.max(0,Math.min(getHeight()-1,dragY+handleDy));
        buffer.selection.extend(cellX(x),cellY(y));
        invalidate();
        if(isAttachedToWindow()){
            if(magnifier==null)magnifier=new Magnifier(this);
            magnifier.show(x,y);
        }
    }
    private void selectionTouch(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_CANCEL||e.getPointerCount()>1||buffer.selection==null){
            clearSelection();
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP)selecting=false;
            return;
        }
        float x=e.getX(),y=e.getY();
        if(action==MotionEvent.ACTION_DOWN){
            selecting=true;dragged=false;downX=x;downY=y;
            double first=Math.hypot(x-edgeX(true),y-handleY(true));
            double last=Math.hypot(x-edgeX(false),y-handleY(false));
            if(Math.min(first,last)>24*getResources().getDisplayMetrics().density){
                clearSelection();
                return;
            }
            adjustingStart=first<last;
            // Keep the endpoint under its handle even when grabbed off center.
            handleDx=edgeX(adjustingStart)-x+(adjustingStart?0.5f:-0.5f)*renderer.mFontWidth;
            handleDy=edgeY(adjustingStart)-y+(adjustingStart?0.5f:-0.5f)*renderer.mFontLineSpacing;
        }else if(action==MotionEvent.ACTION_MOVE){
            if(!dragged){
                if(Math.hypot(x-downX,y-downY)<ViewConfiguration.get(getContext()).getScaledTouchSlop())return;
                dragged=true;
                if(selectionMenu!=null)buffer.selection.grab(adjustingStart);
                else buffer.selection.startAt(cellX(downX),cellY(downY));
            }
            if(selectionMenu!=null)selectionMenu.hide(ActionMode.DEFAULT_HIDE_DURATION);
            dragX=x;dragY=y;
            extendSelection();
            if(!edgePending){edgePending=true;postDelayed(edgeScroll,120);}
        }else if(action==MotionEvent.ACTION_UP){
            endDrag();
            selecting=false;
            showSelectionMenu();
        }
    }
    public ScrollMode scrollMode(){return buffer.mode;}
    public int historyRows(){
        return (buffer.selection==null?buffer.vt.getScreen():buffer.selection.screen).getActiveTranscriptRows();
    }
    public int rowsBack(){return -buffer.top;}
    public void scrollMode(ScrollMode mode){
        clearSelection();
        fling.forceFinished(true);drag=null;buffer.mode=mode;
        if(mode!=ScrollMode.LOCAL){buffer.top=0;inset=0;}
        invalidate();
    }
    public void jump(boolean oldest){
        clearSelection();
        fling.forceFinished(true);
        inset=0;
        buffer.top=oldest?-historyRows():0;
        invalidate();
    }
    private Route route(){
        if(buffer.mode==ScrollMode.LOCAL||buffer.top<0)return Route.HISTORY;
        if(buffer.mode==ScrollMode.PAGES)return Route.PAGE;
        if(buffer.vt.isMouseTrackingActive())return Route.MOUSE;
        return buffer.vt.isAlternateBufferActive()?Route.PAGE:Route.HISTORY;
    }
    private int offset(){return buffer.top<0?inset:0;}
    private void localPixels(int delta){
        int height=renderer.mFontLineSpacing;
        int pos=Math.max(-historyRows()*height,Math.min(0,buffer.top*height+offset()+delta));
        buffer.top=Math.floorDiv(pos,height);
        inset=pos-buffer.top*height;
        postInvalidateOnAnimation();
    }
    @Override public void computeScroll(){
        if(!retired&&route()==Route.HISTORY&&fling.computeScrollOffset()){
            int pos=fling.getCurrY();
            localPixels(pos-lastFling);lastFling=pos;
        }
    }
    private int column(MotionEvent e){return 1+(int)Math.floor(e.getX()/renderer.mFontWidth);}
    private int row(MotionEvent e){
        return 1+(int)Math.floor((e.getY()+offset()-renderer.mFontLineSpacingAndAscent)/renderer.mFontLineSpacing);
    }
    private String liveLine(int row,int col){
        if(buffer.top!=0||buffer.mode==ScrollMode.LOCAL||row<1||row>buffer.rows()||col<1||col>buffer.cols())
            return null;
        return buffer.vt.getSelectedText(0,row-1,buffer.cols()-1,row-1);
    }
    private String targetAt(int row,int col){
        if(row<1||row>buffer.rows()+(offset()>0?1:0)||col<1||col>buffer.cols())return null;
        int y=buffer.top+row-1,start=y,end=y;
        var screen=buffer.vt.getScreen();
        String visible=screen.getSelectedText(0,y,buffer.cols()-1,y);
        int index=PromptChoice.indexAt(visible,col-1);
        if(index<0)return null;
        // Join only real VT soft wraps, never separate lines printed by the host.
        int limit=4096/buffer.cols()+2;
        while(start>-historyRows()&&screen.getLineWrap(start-1)){
            start--;
            if(y-start>limit)return null;
        }
        while(end<buffer.rows()-1&&screen.getLineWrap(end)){
            end++;
            if(end-start>limit)return null;
        }
        if(start<y)index+=screen.getSelectedText(0,start,buffer.cols()-1,y-1).length();
        String target=PreviewTarget.at(start==end?visible:screen.getSelectedText(0,start,buffer.cols()-1,end),index);
        // Absolute visible targets win. A short filename or image label may have a full OSC 8 path.
        if(target!=null&&!PreviewTarget.placeholder(target)&&!PreviewTarget.relative(target))return target;
        int x=col-1;
        if(x>0&&PromptChoice.indexAt(visible,x-1)==PromptChoice.indexAt(visible,x))x--;
        String link=buffer.vt.linkAt(y,x);
        return link!=null?link:target;
    }
    private void scroll(Route target,int steps,MotionEvent event){
        if(target==Route.HISTORY){localPixels(steps*renderer.mFontLineSpacing);return;}
        // No momentum or repeated key injection after lifting a finger in a remote TUI.
        if(target==Route.PAGE){
            buffer.write(steps<0?"\033[5~":"\033[6~");
            return;
        }
        int count=Math.min(Math.abs(steps),4);
        int col=column(event),row=row(event);
        int button=steps<0?TerminalEmulator.MOUSE_WHEELUP_BUTTON:TerminalEmulator.MOUSE_WHEELDOWN_BUTTON;
        for(int i=0;i<count;i++)buffer.vt.sendMouseEvent(button,col,row,true);
    }
    @Override public boolean onGenericMotionEvent(MotionEvent event){
        if(!retired&&event.getActionMasked()==MotionEvent.ACTION_SCROLL){
            if(buffer.selection!=null)return true;
            float amount=event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if(amount!=0){
                fling.forceFinished(true);
                Route target=route();
                int steps=Math.max(1,Math.round(Math.abs(amount)))*(target==Route.HISTORY?3:1);
                scroll(target,amount>0?-steps:steps,event);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }
    @Override protected int computeVerticalScrollRange(){return historyRows()+buffer.rows();}
    @Override protected int computeVerticalScrollOffset(){return historyRows()+buffer.top;}
    @Override protected int computeVerticalScrollExtent(){return buffer.rows();}
    private int px(){return Math.round(font*getResources().getDisplayMetrics().density);}
    private TerminalRenderer makeRenderer(){return new TerminalRenderer(px(),Typeface.MONOSPACE);}
    public boolean ctrl(){return ctrl;}
    public boolean shift(){return shift;}
    public boolean alt(){return alt;}
    public void toggleAlt(){alt=!alt;}
    public void toggleCtrl(){ctrl=!ctrl;}
    public void toggleShift(){shift=!shift;}
    public void clearModifiers(){
        if(!ctrl&&!shift&&!alt)return;
        ctrl=shift=alt=false;
        buffer.listener.modifiersConsumed();
    }
    @Override public boolean performClick(){
        super.performClick();
        requestFocus();
        getContext().getSystemService(InputMethodManager.class).showSoftInput(this,0);
        return true;
    }
    // Accessibility clicks open the keyboard. Only physical taps supply a remote cell.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e){
        if(retired)return false;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)selecting=false;
        if(selecting||buffer.selection!=null){selectionTouch(e);return true;}
        if(e.getPointerCount()>1)multi=true;
        zoom.onTouchEvent(e);gestures.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getActionMasked()==MotionEvent.ACTION_UP)tapLine=null;
        return true;
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){fit();}
    private void fit(){
        clearSelection();
        if(getWidth()<1 || getHeight()<1)return;
        inset=0;
        int cols=Math.min(600,(int)(getWidth()/renderer.mFontWidth));
        int rows=Math.min(300,(getHeight()-renderer.mFontLineSpacingAndAscent)/renderer.mFontLineSpacing);
        if(cols<4 || rows<2)return;
        if(cols!=buffer.cols() || rows!=buffer.rows()){
            fling.forceFinished(true);
            int anchor=historyRows()+buffer.top;
            boolean keep=buffer.top<0&&cols==buffer.cols();
            buffer.vt.resize(cols,rows,Math.round(renderer.mFontWidth),renderer.mFontLineSpacing);
            buffer.top=keep?Math.min(0,anchor-historyRows()):0;
            buffer.listener.resize(cols,rows);
        }
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        int shift=offset();
        if(shift>0){
            canvas.save();
            canvas.translate(0,-shift);
        }
        canvas.drawColor(buffer.vt.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]);
        TerminalSelection range=buffer.selection;
        if(range==null){
            renderer.render(buffer.vt,canvas,buffer.top,-1,-1,-1,-1,shift>0);
        }else renderer.render(buffer.vt,canvas,buffer.top,range.firstRow(),range.lastRow(),
                range.firstColumn(),range.lastColumn(),shift>0,range.screen);
        if(shift>0)canvas.restore();
        if(range!=null){drawHandle(canvas,true);drawHandle(canvas,false);}
        if(buffer.top<0){
            float width=3*getResources().getDisplayMetrics().density;
            float height=Math.max(6*width,(float)getHeight()*buffer.rows()/computeVerticalScrollRange());
            float y=(getHeight()-height)*(computeVerticalScrollOffset()+(float)shift/renderer.mFontLineSpacing)/historyRows();
            canvas.drawRoundRect(getWidth()-width,y,getWidth(),y+height,width/2,width/2,thumb);
        }
    }
    public static String shifted(String value){
        if(value.length()!=1)return value;
        char c=value.charAt(0);
        int i="1234567890-=[]\\;',./`".indexOf(c);
        return String.valueOf(i<0?Character.toUpperCase(c):"!@#$%^&*()_+{}|:\"<>?~".charAt(i));
    }
    public void type(String value){
        if(value.isEmpty())return;
        if(shift)value=shifted(value);
        if(ctrl && value.length()==1){
            char key=Character.toUpperCase(value.charAt(0));
            if(shift && (key=='C'||key=='V')){
                clearModifiers();
                if(key=='C')buffer.listener.copy();else buffer.listener.paste();
                return;
            }
            if(key>='@' && key<='_')value=String.valueOf((char)(key-64));
            else if(key==' ')value="\0";
        }
        writeInput(alt?"\033"+value:value);
    }
    private void writeInput(String value){
        clearSelection();
        fling.forceFinished(true);
        clearModifiers();
        if(buffer.top!=0){buffer.top=0;invalidate();}
        buffer.listener.interaction();
        if(value.equals("\r"))buffer.listener.submit(buffer.cursorLine());
        buffer.write(value);
    }
    public boolean key(int code,int mods){
        if(code==KeyEvent.KEYCODE_ESCAPE&&clearSelection())return true;
        if(alt)mods|=KeyHandler.KEYMOD_ALT;
        if(ctrl)mods|=KeyHandler.KEYMOD_CTRL;
        if(shift)mods|=KeyHandler.KEYMOD_SHIFT;
        String value=KeyHandler.getCode(code,mods,buffer.vt.isCursorKeysApplicationMode(),buffer.vt.isKeypadApplicationMode());
        if(value==null)return false;
        writeInput(value);
        return true;
    }
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(code==KeyEvent.KEYCODE_BACK || KeyEvent.isModifierKey(code))return super.onKeyDown(code,event);
        if((ctrl||event.isCtrlPressed()) && (shift||event.isShiftPressed())){
            if(code==KeyEvent.KEYCODE_C||code==KeyEvent.KEYCODE_V)clearModifiers();
            if(code==KeyEvent.KEYCODE_C){buffer.listener.copy();return true;}
            if(code==KeyEvent.KEYCODE_V){buffer.listener.paste();return true;}
        }
        int mods=(event.isCtrlPressed()?KeyHandler.KEYMOD_CTRL:0) |
                (event.isAltPressed()?KeyHandler.KEYMOD_ALT:0) | (event.isShiftPressed()?KeyHandler.KEYMOD_SHIFT:0);
        if(key(code,mods))return true;
        int cp=event.getUnicodeChar(event.getMetaState() & ~(KeyEvent.META_CTRL_MASK|KeyEvent.META_ALT_MASK));
        if(cp<=0 || !Character.isValidCodePoint(cp))return super.onKeyDown(code,event);
        if(event.isCtrlPressed())ctrl=true;
        if(event.isAltPressed())alt=true;
        type(new String(Character.toChars(cp)));
        return true;
    }
    private boolean retired;
    private int imeGeneration;
    @Override protected void onDetachedFromWindow(){clearSelection();super.onDetachedFromWindow();}
    public void releaseInput(){
        imeGeneration++;
        clearSelection();
        fling.forceFinished(true);
        clearModifiers();
    }
    public void retire(){retired=true;releaseInput();}
    @Override public boolean onCheckIsTextEditor(){return true;}
    @Override public InputConnection onCreateInputConnection(EditorInfo out){
        // Visible-password and no-suggestions modes disable CJK candidate input on some IMEs.
        out.inputType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_NORMAL;
        out.initialSelStart=out.initialSelEnd=0;
        out.imeOptions=EditorInfo.IME_ACTION_NONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI
                |EditorInfo.IME_FLAG_NO_FULLSCREEN|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        return new TerminalInput(++imeGeneration);
    }

    /** Only the IME's pending composition is editable. The remote shell owns committed text. */
    private final class TerminalInput extends BaseInputConnection {
        private final int generation;
        private boolean closed;
        TerminalInput(int generation){super(TerminalPane.this,true);this.generation=generation;}
        private boolean active(){return !retired&&!closed&&generation==imeGeneration;}
        private void syncSelection(){
            Editable text=getEditable();
            if(!isAttachedToWindow())return;
            getContext().getSystemService(InputMethodManager.class).updateSelection(TerminalPane.this,
                    Selection.getSelectionStart(text),Selection.getSelectionEnd(text),
                    getComposingSpanStart(text),getComposingSpanEnd(text));
        }
        @Override public boolean setComposingText(CharSequence text,int cursor){
            if(!active())return false;
            boolean accepted=super.setComposingText(text,cursor);
            syncSelection();
            return accepted;
        }
        @Override public boolean commitText(CharSequence text,int cursor){
            if(!active())return false;
            String value=text.toString();
            Editable pending=getEditable();
            removeComposingSpans(pending);
            pending.clear();
            Selection.setSelection(pending,0);
            syncSelection();
            type(value.replace("\r\n","\n").replace('\n','\r'));
            return true;
        }
        @Override public boolean finishComposingText(){
            if(!active())return false;
            if(getEditable().length()!=0)return commitText(getEditable(),1);
            return super.finishComposingText();
        }
        @Override public boolean deleteSurroundingText(int before,int after){
            return delete(before,after,false);
        }
        @Override public boolean deleteSurroundingTextInCodePoints(int before,int after){
            return delete(before,after,true);
        }
        private boolean delete(int before,int after,boolean codePoints){
            if(!active()||before<0||after<0)return false;
            Editable pending=getEditable();
            if(pending.length()>0){
                // BaseInputConnection protects the composing span from surrounding
                // deletes. A terminal must never forward these to the shell.
                int pos=Math.max(0,Selection.getSelectionEnd(pending));
                int start=pos-Math.min(before,pos);
                int end=pos+Math.min(after,pending.length()-pos);
                if(codePoints){
                    start=Character.offsetByCodePoints(pending,pos,-Math.min(before,Character.codePointCount(pending,0,pos)));
                    end=Character.offsetByCodePoints(pending,pos,Math.min(after,Character.codePointCount(pending,pos,pending.length())));
                }
                pending.delete(start,end);
                Selection.setSelection(pending,start);
                syncSelection();
                return true;
            }
            for(int n=0;n<Math.min(64,before);n++)type("\177");
            for(int n=0;n<Math.min(64,after);n++)key(KeyEvent.KEYCODE_FORWARD_DEL,0);
            return true;
        }
        @Override public boolean sendKeyEvent(KeyEvent e){
            if(!active())return false;
            if(e.getAction()==KeyEvent.ACTION_MULTIPLE&&e.getKeyCode()==KeyEvent.KEYCODE_UNKNOWN
                    &&e.getCharacters()!=null)return commitText(e.getCharacters(),1);
            if(e.getKeyCode()==KeyEvent.KEYCODE_DEL&&getEditable().length()>0){
                if(e.getAction()==KeyEvent.ACTION_DOWN)delete(1,0,true);
                return true;
            }
            return super.sendKeyEvent(e);
        }
        @Override public boolean performEditorAction(int action){
            if(!active())return false;
            finishComposingText();type("\r");return true;
        }
        @Override public void closeConnection(){
            closed=true;
            getEditable().clear();
            super.closeConnection();
        }
    }
}
