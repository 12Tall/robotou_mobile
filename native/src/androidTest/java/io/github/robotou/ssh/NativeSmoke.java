package io.github.robotou.ssh;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.*;
import com.termux.view.TerminalPane;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;

/** API 29+ test AVD only. Optional SSH phase talks to the local test fixture. */
public final class NativeSmoke extends Instrumentation {
    private NativeActivity activity;
    private Bundle params;
    private String step;
    private boolean automatic;
    @Override public void onCreate(Bundle args){params=args;start();}
    private void stage(String label){
        step=label;
        Bundle b=new Bundle();b.putString("stage",label);sendStatus(1,b);
    }
    private void until(BooleanSupplier predicate) throws InterruptedException {
        long deadline=android.os.SystemClock.elapsedRealtime()+210000;
        while(android.os.SystemClock.elapsedRealtime()<deadline){
            boolean[] ok={false};
            runOnMainSync(()->ok[0]=predicate.getAsBoolean());
            if(ok[0])return;
            Thread.sleep(300);
        }
        throw new AssertionError("timeout");
    }
    private void collect(View view,List<View> all){
        if(!view.isShown())return;
        all.add(view);
        if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),all);
    }
    private List<View> views(){
        List<View> all=new ArrayList<>();
        for(View w:WindowInspector.getGlobalWindowViews())collect(w,all);
        return all;
    }
    private boolean click(String label){
        for(View v:views())if(v instanceof TextView text && !(v instanceof EditText)&&label.contentEquals(text.getText())){
            while(!v.isClickable() && v.getParent() instanceof View parent)v=parent;
            return v.isEnabled()&&v.performClick();
        }
        return false;
    }
    private boolean accept(){
        for(View v:views())if(v.getId()==android.R.id.button1)return v.isEnabled()&&v.performClick();
        return false;
    }
    private void password() throws Exception{
        until(()->{
            for(View v:views())if(v instanceof EditText f && f.getHint()!=null &&
                f.getHint().toString().equals(activity.getString(R.string.password))){
                for(View item:views())if(item instanceof CheckBox remember && remember.getText().toString().equals(activity.getString(R.string.save_password))){
                    if(remember.isChecked())throw new AssertionError();
                    if(automatic)remember.setChecked(true);
                }
                boolean enabled=false;
                for(View item:views())if(item instanceof CheckBox cb&&activity.getString(R.string.password_ime).contentEquals(cb.getText())){
                    if(!cb.isChecked())cb.performClick();
                    enabled=true;
                }
                if(!enabled||!(f.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod)
                    ||(f.getInputType()&android.text.InputType.TYPE_MASK_VARIATION)!=0)throw new AssertionError("masked IME");
                f.setText(params.getString("testValue"));return accept();
            }
            return false;
        });
    }
    private void launch(){
        activity=(NativeActivity)startActivitySync(new Intent(getTargetContext(),NativeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private boolean contains(String s){
        return activity.current!=null && activity.current.buffer!=null && activity.current.buffer.text().contains(s);
    }
    private void testStore() throws Exception {
        CredentialStore store=activity.credentials;
        String id=UUID.randomUUID().toString();
        byte[] sample={1,0,5,7},part={9,0,0,12};
        String encrypted=CredentialStore.seal("fixture user",sample,part);
        long rev=store.revision(id);
        if(!store.publish(id,rev,encrypted))throw new AssertionError();
        try{
            byte[][] restored=store.read(id,"fixture user",true);
            if(!Arrays.equals(restored[0],sample)||!Arrays.equals(restored[1],part))throw new AssertionError();
            try{
                store.read(id,"other account",true);
                throw new AssertionError("credential binding");
            }catch(java.security.GeneralSecurityException expected){}
        }finally{store.remove(id);}
        if(store.publish(id,rev,encrypted)||store.has(id))throw new AssertionError("stale save");
        rev=store.revision(id);
        if(!store.stageDeviceKey(id,rev,encrypted)||!store.selectDeviceKey(id,rev,"test")||
                !store.has(id)||!store.usesDeviceKey(id))throw new AssertionError("device login");
        if(!store.selectDeviceKey(id,rev+1,null)||store.has(id)||!store.hasDeviceKey(id))
            throw new AssertionError("original login");
        store.remove(id);
        if(store.hasDeviceKey(id)||store.stageDeviceKey(id,rev+2,encrypted))
            throw new AssertionError("stale device key");
    }
    private void inputTest(){
        StringBuilder sent=new StringBuilder();
        TerminalPane pane=new TerminalPane(activity,new TerminalPane.Buffer(new TerminalPane.Listener(){
            public void write(byte[] bytes){sent.append(new String(bytes,StandardCharsets.UTF_8));}
            public void resize(int w,int h){}
            public void copy(){}
            public void paste(){}
            public void modifiersConsumed(){}
        }));
        pane.toggleShift();
        pane.onCreateInputConnection(new android.view.inputmethod.EditorInfo()).commitText("a",1);
        pane.type("b");
        pane.toggleShift();pane.type("1");
        pane.toggleShift();pane.type(".");
        pane.toggleShift();pane.key(KeyEvent.KEYCODE_TAB,0);
        pane.toggleCtrl();pane.toggleShift();pane.key(KeyEvent.KEYCODE_DPAD_LEFT,0);
        pane.toggleCtrl();pane.type("c");
        DirectionPad pad=new DirectionPad(10,code->pane.key(code,0));
        Button button=new Button(activity);
        int[] taps={0};
        button.setOnClickListener(v->taps[0]++);
        for(int[] event:new int[][]{{MotionEvent.ACTION_DOWN,0},{MotionEvent.ACTION_MOVE,21},{MotionEvent.ACTION_UP,21},
                {MotionEvent.ACTION_DOWN,0},{MotionEvent.ACTION_CANCEL,0},{MotionEvent.ACTION_DOWN,0},{MotionEvent.ACTION_UP,1}}){
            MotionEvent e=MotionEvent.obtain(0,0,event[0],event[1],0,0);
            pad.onTouch(button,e);
            e.recycle();
        }
        if(!sent.toString().equals("Ab!>\033[Z\033[1;6D\003\033[C\033[C")||taps[0]!=1||pane.ctrl()||pane.shift())
            throw new AssertionError("modifiers");
        sent.setLength(0);
        pane.toggleAlt();pane.type("b");pane.type("c");
        pane.toggleAlt();pane.key(KeyEvent.KEYCODE_DPAD_RIGHT,0);
        pane.toggleAlt();pane.toggleAlt();pane.type("d");
        if(!sent.toString().equals("\033bc\033[1;3Cd")||pane.alt())throw new AssertionError("Alt");
        sent.setLength(0);
        android.view.inputmethod.EditorInfo info=new android.view.inputmethod.EditorInfo();
        android.view.inputmethod.InputConnection ime=pane.onCreateInputConnection(info);
        if(info.inputType!=android.text.InputType.TYPE_CLASS_TEXT||info.initialSelStart!=0)
            throw new AssertionError("IME flags");
        ime.setComposingText("ni",1);
        ime.setComposingText("nihaoo",1);
        ime.deleteSurroundingText(1,0);
        if(sent.length()!=0||!"nihao".contentEquals(ime.getTextBeforeCursor(10,0)))
            throw new AssertionError("preedit");
        ime.commitText("你好",1);ime.finishComposingText();
        ime.setComposingText("中文",1);ime.finishComposingText();
        ime.commitText(" UTF-8",1);
        if(!"你好中文 UTF-8".contentEquals(sent))throw new AssertionError("Chinese commit");
        ime.setComposingText("cancel",1);ime.setComposingText("",1);ime.finishComposingText();
        pane.onCreateInputConnection(info);
        if(ime.commitText("stale",1)||!"你好中文 UTF-8".contentEquals(sent))throw new AssertionError("IME restart");
    }
    private void captureTerminal(String filename) throws Exception {
        waitForIdleSync();
        android.graphics.Bitmap image=getUiAutomation().takeScreenshot();
        if(image==null)throw new AssertionError("capture failed");
        try{
            int[] pos=new int[2];
            runOnMainSync(()->activity.pane.getLocationOnScreen(pos));
            int ink=0;
            for(int y=pos[1];y<pos[1]+activity.pane.getHeight();y++)
                for(int x=pos[0];x<pos[0]+activity.pane.getWidth();x++)if((image.getPixel(x,y)&0xffffff)!=0)ink++;
            if(ink<20)throw new AssertionError("blank terminal capture");
            if("yes".equals(params.getString("capture"))){
                try(var out=activity.openFileOutput(filename,android.content.Context.MODE_PRIVATE)){
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                }
            }
        }finally{image.recycle();}
    }
    private void keyboardTest(){
        Button pad=null;
        Button esc=null,tab=null;
        for(View v:views())if(v instanceof Button b){
            if(b.getBackground() instanceof DirectionIcon)pad=b;
            if("Esc".contentEquals(b.getText()))esc=b;
            if("Tab".contentEquals(b.getText()))tab=b;
            if("⌨".contentEquals(b.getText()))throw new AssertionError("keyboard icon");
        }
        if(pad==null || !activity.pane.hasFocus())throw new AssertionError("pad");
        if(esc==null||tab==null||((ViewGroup)esc.getParent()).getChildAt(0)!=esc)
            throw new AssertionError("fixed key layout");
        ViewGroup row=(ViewGroup)pad.getParent();
        if(Math.abs(pad.getLeft()+pad.getRight()-row.getWidth())>1)
            throw new AssertionError("centered pad");
        HorizontalScrollView left=(HorizontalScrollView)row.getChildAt(0);
        HorizontalScrollView right=(HorizontalScrollView)row.getChildAt(2);
        HorizontalScrollView digits=(HorizontalScrollView)((ViewGroup)esc.getParent()).getChildAt(1);
        String[] names={"Tab","Ctrl","Shift","Alt"};
        for(int i=0;i<names.length;i++)
            if(!names[i].contentEquals(((Button)((ViewGroup)left.getChildAt(0)).getChildAt(i)).getText()))
                throw new AssertionError("modifier order");
        for(HorizontalScrollView strip:new HorizontalScrollView[]{left,right,digits}){
            strip.scrollTo(10000,0);
            if(strip.getChildAt(0).getWidth()>strip.getWidth() && strip.getScrollX()==0)
                throw new AssertionError("scroll");
            strip.scrollTo(0,0);
        }
        if(!click("Alt")||!activity.pane.alt()||!click("Alt")||activity.pane.alt())
            throw new AssertionError("Alt toggle");
        if(!click("Shift")||!click("!")||activity.pane.shift())throw new AssertionError("shift");
        float step=activity.getResources().getDisplayMetrics().density*19;
        for(int[] dir:new int[][]{{0,-1},{0,1},{-1,0},{1,0}}){
            for(int a:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
                float d=a==MotionEvent.ACTION_DOWN?0:step;
                MotionEvent e=MotionEvent.obtain(0,0,a,20+d*dir[0],20+d*dir[1],0);
                pad.dispatchTouchEvent(e);e.recycle();
            }
        }
        if(!activity.pane.hasFocus())throw new AssertionError("focus");
        activity.pane.type("\025");
    }
    private void tapKeyboard() throws Exception {
        if(android.os.Build.VERSION.SDK_INT<30 || android.provider.Settings.Secure.getInt(
                activity.getContentResolver(),"show_ime_with_hard_keyboard",0)!=1)return;
        stage("tap terminal for IME");
        runOnMainSync(()->tapCell(activity.pane,1,2,false));
        until(()->activity.pane.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime()));
        runOnMainSync(()->activity.pane.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime()));
        until(()->!activity.pane.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime()));
    }
    private boolean item(String label){
        for(View v:views())if(v instanceof ListView list){
            for(int i=0;i<list.getCount();i++)if(list.getItemAtPosition(i).toString().equals(label))
                return list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));
        }
        return false;
    }
    private boolean cancelDialog(){
        for(View v:views())if(v.getId()==android.R.id.button2)return v.isEnabled()&&v.performClick();
        return false;
    }
    private void tapCell(TerminalPane pane,int col,int row,boolean cancel){
        long start=android.os.SystemClock.uptimeMillis();
        float x=(col-0.5f)*pane.getWidth()/activity.current.buffer.cols();
        float y=(row-0.35f)*pane.getHeight()/activity.current.buffer.rows();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(start,start+action*30,action,x,y,0);
            pane.dispatchTouchEvent(e);e.recycle();
        }
    }
    private void swipe(TerminalPane pane,float distance){
        long start=android.os.SystemClock.uptimeMillis();
        int i=0;
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(start,start+i++*60,action,90,260+(action==MotionEvent.ACTION_DOWN?0:distance),0);
            pane.dispatchTouchEvent(e);e.recycle();
        }
    }
    private void scrollTest(){
        StringBuilder sent=new StringBuilder();
        TerminalPane.Buffer buffer=new TerminalPane.Buffer(new TerminalPane.Listener(){
            public void write(byte[] data){sent.append(new String(data,StandardCharsets.UTF_8));}
            public void resize(int w,int h){}
            public void copy(){}
            public void paste(){}
            public void modifiersConsumed(){}
        });
        TerminalPane pane=new TerminalPane(activity,buffer);
        pane.layout(0,0,480,620);
        StringBuilder output=new StringBuilder();
        for(int i=0;i<1600;i++)output.append("line ").append(i).append("\r\n");
        buffer.append(output.toString().getBytes(StandardCharsets.UTF_8));
        swipe(pane,210);
        if(pane.rowsBack()==0||!buffer.text().contains("line 0\n")||sent.length()!=0)throw new AssertionError("local scroll");
        pane.jump(true);
        if(pane.rowsBack()!=pane.historyRows())throw new AssertionError("oldest");
        pane.layout(0,0,480,440);
        if(pane.rowsBack()!=pane.historyRows())throw new AssertionError("keyboard anchor");
        pane.jump(false);
        buffer.append("\033[?1003h\033[?1006h".getBytes(StandardCharsets.UTF_8));
        swipe(pane,-180);
        if(!sent.toString().startsWith("\033[<65;"))throw new AssertionError("wheel down");
        sent.setLength(0);
        pane.scrollMode(TerminalPane.ScrollMode.LOCAL);swipe(pane,180);
        if(sent.length()!=0||pane.rowsBack()==0)throw new AssertionError("override");
        pane.scrollMode(TerminalPane.ScrollMode.PAGES);swipe(pane,240);
        if(!sent.toString().equals("\033[5~"))throw new AssertionError("page up");
        pane.retire();swipe(pane,-240);
        if(!sent.toString().equals("\033[5~"))throw new AssertionError("retired");
    }
    private void switching() throws Exception {
        stage("second host");
        NativeActivity.Tab first=activity.current;
        org.json.JSONObject host=new org.json.JSONObject(first.host.toString());
        host.put("port",Integer.parseInt(params.getString("other")));
        host.put("id",UUID.randomUUID().toString().replace("-",""));
        host.put("mode","plain");host.put("keepAlive",30);
        android.view.inputmethod.InputConnection[] old=new android.view.inputmethod.InputConnection[1];
        runOnMainSync(()->{
            old[0]=activity.pane.onCreateInputConnection(new android.view.inputmethod.EditorInfo());
            activity.pane.toggleShift();
            activity.start(host);
        });
        password();
        until(()->click(activity.getString(R.string.trust)));
        stage("remote mouse button");
        until(()->contains("[Allow]")&&activity.pane.getHeight()>0);
        runOnMainSync(()->{tapCell(activity.pane,2,1,true);tapCell(activity.pane,2,1,false);});
        stage("remote wheel");
        until(()->contains("Latest message")&&activity.pane.getHeight()>0);
        runOnMainSync(()->swipe(activity.pane,70));
        until(()->contains("Earlier message"));
        stage("remote page");
        runOnMainSync(()->swipe(activity.pane,-245));
        stage("keyboard-only choice");
        until(()->contains("1. Allow once"));
        runOnMainSync(()->tapCell(activity.pane,5,1,false));until(this::cancelDialog);
        stage("tap choice after cancel");
        waitForIdleSync();
        until(()->activity.hasWindowFocus()&&contains("1. Allow once"));
        runOnMainSync(()->tapCell(activity.pane,5,1,false));
        until(this::accept);
        stage("verify selected digit");
        until(()->contains("other session")&&activity.current.signal==TerminalSignals.Signal.ATTENTION);
        NativeActivity.Tab other=activity.current;
        stage("switch between live sessions");
        runOnMainSync(()->{
            if(activity.pane.shift()||old[0].commitText("stale",1))throw new AssertionError("stale input");
            if(activity.connection(other.id).onlineSession().getServerAliveInterval()!=30000)throw new AssertionError("keepalive");
        });
        if(tablet()){
            until(()->{
                for(View v:views())if(v instanceof TextView label && v.isClickable()
                        && label.getText().toString().contains(first.label()))return v.performClick();
                return false;
            });
        }else{
            until(()->click(activity.getString(R.string.tabs))||click("● "+activity.getString(R.string.tabs)));
            until(()->{
                for(View v:views())if(v instanceof ListView list){
                    for(int i=0;i<list.getCount();i++)if(list.getItemAtPosition(i).toString().contains(first.label()))
                        return list.performItemClick(list.getChildAt(i),i,list.getItemIdAtPosition(i));
                }
                return false;
            });
        }
        until(()->activity.current==first&&contains("test session"));
        runOnMainSync(()->{
            if(activity.pane.shift()||activity.matches(other,activity.connection(other.id)))throw new AssertionError();
            activity.open(other);
            activity.pane.type("yes\r");
        });
        stage("remote exit");
        until(()->other.signal==TerminalSignals.Signal.DONE);
        runOnMainSync(()->activity.open(first));
        until(()->activity.current==first&&first.state.equals("online"));
    }
    private boolean tablet(){return activity.getResources().getConfiguration().smallestScreenWidthDp>=600;}
    private boolean treeRow(String suffix,boolean click){
        for(View v:views())if(v instanceof ListView list&&list.getAdapter() instanceof RemoteTree){
            for(int i=0;i<list.getCount();i++){
                TextView row=(TextView)list.getAdapter().getView(i,null,list);
                if(row.getText().toString().endsWith(suffix))
                    return !click||list.performItemClick(row,i,list.getItemIdAtPosition(i));
            }
        }
        return false;
    }
    private void tabletTree() throws Exception {
        stage("tablet sidebar");
        until(()->click("☰"));until(()->click("☰"));
        until(()->click(activity.getString(R.string.files)));
        until(()->treeRow("tree-fixture",true));
        until(()->treeRow("leaf.txt",false));
        captureTerminal("fixture-tree.png");
        until(()->treeRow("leaf.txt",true));
        until(()->{
            for(View v:views())if(v instanceof TextView t && activity.getString(R.string.download).contentEquals(t.getText()))
                return true;
            return false;
        });
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        until(this::cancelDialog);
        until(()->treeRow("tree-fixture",true));
        until(()->!treeRow("leaf.txt",false));
        // The file menu remembers its parent. Return to home for the clipboard upload.
        until(()->click("~"));
        until(()->{
            for(View v:views())if(v instanceof TextView t && activity.getString(R.string.file_actions).contentEquals(t.getText()))
                return cancelDialog();
            return false;
        });
        until(()->click(activity.getString(R.string.tabs)));
    }
    private void passwordPrompt() throws Exception {
        stage("masked password input");
        runOnMainSync(()->activity.pane.type("masked\r"));
        until(()->contains("test hidden input"));
        until(()->click("•••"));until(()->item(activity.getString(R.string.terminal_password)));
        until(()->{
            for(View v:views())if(v instanceof EditText f&&activity.getString(R.string.terminal_password).contentEquals(f.getHint())){
                if(!(f.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod))
                    throw new AssertionError("visible password");
                for(View view:views())if(view instanceof CheckBox cb&&activity.getString(R.string.password_ime).contentEquals(cb.getText()))
                    cb.performClick();
                f.setText("中文42");return accept();
            }
            return false;
        });
        runOnMainSync(()->activity.pane.type("!\r"));
        until(()->contains("hidden input ok"));
        if(contains("中文42"))throw new AssertionError("password echoed");
    }
    private void features() throws Exception {
        stage("rename");
        until(()->click("•••"));until(()->item(activity.getString(R.string.rename_session)));
        String alias="Terminal "+params.getString("port");
        until(()->{
            for(View v:views())if(v instanceof EditText field){
                field.setText(alias);return accept();
            }
            return false;
        });
        until(()->alias.equals(activity.current.label()));
        stage("host info");
        until(()->click(alias));
        until(()->{
            for(View v:views())if(v instanceof TextView tv&&tv.getText().toString().contains("Linux"))return cancelDialog();
            return false;
        });
        stage("conversation scrolling menu");
        until(()->click("•••"));until(()->item(activity.getString(R.string.scroll_title)));
        until(()->item(activity.getString(R.string.scroll_remote)));
        until(()->activity.pane.scrollMode()==TerminalPane.ScrollMode.PAGES);
        until(()->click("•••"));until(()->item(activity.getString(R.string.scroll_title)));
        until(()->item(activity.getString(R.string.scroll_auto)));
        until(()->activity.pane.scrollMode()==TerminalPane.ScrollMode.AUTO);
        stage("key order");
        until(()->click("•••"));until(()->item(activity.getString(R.string.arrange_keys)));
        for(String key:new String[]{"/","."}){
            until(()->{
                for(View v:views())if(v instanceof Button b&&key.contentEquals(b.getText())&&
                    v.getRootView()!=activity.getWindow().getDecorView())return b.performClick();
                return false;
            });
        }
        until(this::accept);
        until(()->KeyOrder.load(activity.getSharedPreferences("library",0),false).get(0).equals("/"));
        until(()->click("•••"));until(()->item(activity.getString(R.string.arrange_keys)));
        until(()->click(activity.getString(R.string.reset)));until(this::accept);
        until(()->KeyOrder.load(activity.getSharedPreferences("library",0),false).get(0).equals("."));
        stage("alerts");
        runOnMainSync(()->{
            NativeActivity.Tab s=activity.current;
            s.buffer.append(new byte[]{7});
            if(s.signal!=TerminalSignals.Signal.ATTENTION)throw new AssertionError();
            activity.pane.type("\025");
            if(s.signal!=TerminalSignals.Signal.NONE)throw new AssertionError();
        });
        if(!"yes".equals(params.getString("sftp")))return;
        if(tablet())tabletTree();
        stage("clipboard");
        android.content.ContentResolver cr=activity.getContentResolver();
        android.content.ContentValues values=new android.content.ContentValues();
        values.put("_display_name","sample image.png");values.put("mime_type","image/png");
        android.net.Uri uri=cr.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        try{
            try(java.io.OutputStream out=cr.openOutputStream(uri)){out.write(new byte[]{0,1,2,3,-1});}
            runOnMainSync(()->{
                activity.getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newUri(cr,"fixture",uri));
                activity.pane.toggleCtrl();activity.pane.toggleShift();activity.pane.type("v");
            });
            stage("select destination");
            until(()->click(activity.getString(R.string.send_here)));
            stage("confirm upload");
            until(()->{
                for(View v:views())if(v instanceof EditText f){
                    f.setText("sample image.png");return accept();
                }
                return false;
            });
            stage("paste path");
            until(()->click(activity.getString(R.string.paste_path)));
            until(()->contains("sample image.png'"));
            runOnMainSync(()->activity.pane.type("\025"));
        }finally{cr.delete(uri,null,null);}
    }
    private void testLocales(){
        String[][] cases={
            {"en-US","Settings"},{"zh-CN","设置"},{"zh-SG","设置"},{"zh-TW","設定"},
            {"zh-HK","設定"},{"zh-Hant","設定"},{"ja-JP","設定"},{"ko-KR","설정"},
            {"es-MX","Ajustes"},{"fr-CA","Réglages"},{"de-AT","Einstellungen"},
            {"pt-BR","Configurações"},{"pt-PT","Configurações"},{"ru-RU","Настройки"},
            {"it-IT,ko-KR","설정"},{"it-IT","Settings"},{"en-US,ja-JP","Settings"}
        };
        for(String[] item:cases){
            android.content.res.Configuration config=new android.content.res.Configuration();
            config.setLocales(android.os.LocaleList.forLanguageTags(item[0]));
            android.content.Context context=activity.createConfigurationContext(config);
            String actual=context.getString(R.string.settings);
            if(!item[1].equals(actual))throw new AssertionError(item[0]+" got "+actual);
            String confirm=context.getString(R.string.confirm,"user@host","test-fingerprint");
            if(!confirm.contains("user@host")||!confirm.contains("test-fingerprint"))
                throw new AssertionError("incomplete host verification "+item[0]);
            if(!context.getString(R.string.send_key,"7").contains("7"))
                throw new AssertionError("missing choice "+item[0]);
        }
    }
    private void testUpdates() throws Exception {
        String json="[{\"tag_name\":\"android-v0.4.10\",\"prerelease\":true,\"assets\":[{\"name\":\"robotou-android-0.4.10.apk\","
            +"\"browser_download_url\":\"https://github.com/12Tall/robotou_mobile/releases/download/android-v0.4.10/robotou-android-0.4.10.apk\","
            +"\"size\":9999,\"state\":\"uploaded\",\"digest\":\"sha256:"+String.format("%064d",0)+"\"}]}]";
        if(Updates.latest(json.replace("robotou_mobile","robotou"),"0.4.9")!=null||
                Updates.latest(json,"0.4.9")==null||Updates.latest(json,"0.4.10")!=null||
                Updates.latest(json.replace("github.com","example.org"),"0.4.1")!=null||
                Updates.latest(json.replace("sha256","wrong"),"0.4.1")!=null||
                Updates.latest(json.replace("prerelease","draft"),"0.4.1")!=null)
            throw new AssertionError();
        if(Updates.verified(activity.getPackageManager(),activity.getPackageName(),
            new java.io.File(activity.getApplicationInfo().sourceDir),BuildConfig.VERSION_NAME))throw new AssertionError("same build");
    }
    private boolean recorded(NativeActivity.Tab tab){
        return activity.getSharedPreferences("library",0).getString("data","").contains(tab.id);
    }
    private boolean menuFor(NativeActivity.Tab tab){
        if(activity.current==tab)return click("•••");
        for(View view:views())if(view.getTag()==tab)return view.performLongClick();
        return false;
    }
    private void endSession(NativeActivity.Tab tab,boolean online) throws Exception {
        String end=activity.getString(R.string.shutdown_remove);
        if(!online)runOnMainSync(()->activity.detach(tab));
        stage("cancel shutdown");
        until(()->menuFor(tab));until(()->item(end));until(this::cancelDialog);
        if(!recorded(tab))throw new AssertionError("removed on cancel");
        if(online){
            stage("failed shutdown retains live session");
            until(()->menuFor(tab));until(()->item(end));until(this::accept);
            until(()->tab.ending==null&&"online".equals(tab.state)&&recorded(tab));
        }
        stage(online?"end online":"end detached");
        until(()->menuFor(tab));until(()->item(end));until(this::accept);
        if(!online)password();
        until(()->activity.current==null&&!recorded(tab));
    }
    private void keyLogin(String profile) throws Exception {
        for(int attempt=0;attempt<4;attempt++){
            stage("device key "+attempt);
            until(()->click("•••"));
            until(()->{
                for(View v:views())if(v instanceof ListView list){
                    for(int i=0;i<list.getCount();i++)if(list.getItemAtPosition(i).toString().contains("ssh-copy-id"))
                        return list.performItemClick(list.getChildAt(i),i,list.getItemIdAtPosition(i));
                }
                return false;
            });
            if(attempt==0){
                until(()->{for(View v:views())if(v.getId()==android.R.id.button2)return v.performClick();return false;});
                if(activity.credentials.hasDeviceKey(profile))throw new AssertionError("cancel");
                continue;
            }
            long revision=activity.credentials.revision(profile);
            until(this::accept);
            until(this::accept);
            if(attempt==1){
                if(!activity.credentials.hasDeviceKey(profile)||activity.credentials.usesDeviceKey(profile)
                        ||activity.credentials.revision(profile)!=revision)throw new AssertionError("failed verification");
                continue;
            }
            if(!activity.credentials.usesDeviceKey(profile)||activity.credentials.revision(profile)<=revision)
                throw new AssertionError("key not enabled");
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            getTargetContext().getSharedPreferences("library",0).edit().putBoolean("autoUpdate",false).apply();
            stage("launch");
            launch();
            stage("locales");testLocales();
            stage("updates");testUpdates();
            stage("keystore");
            testStore();
            stage("support");
            until(()->click("⚙"));
            until(()->item(activity.getString(R.string.support_title)));
            String[] destination={null};
            ActivityMonitor monitor=new ActivityMonitor(){
                @Override public ActivityResult onStartActivity(Intent intent){
                    if(!Intent.ACTION_VIEW.equals(intent.getAction()))return null;
                    destination[0]=intent.getDataString();
                    return new ActivityResult(android.app.Activity.RESULT_CANCELED,null);
                }
            };
            addMonitor(monitor);
            try{
                until(()->click(activity.getString(R.string.github_sponsors)));
                if(!"https://github.com/sponsors/12Tall".equals(destination[0]))
                    throw new AssertionError("GitHub Sponsors destination");
            }finally{removeMonitor(monitor);}
            for(int method:new int[]{R.string.alipay,R.string.wechat_pay}){
                String label=activity.getString(method);
                until(()->{
                    for(View v:views())if(v instanceof RadioButton b && label.contentEquals(b.getText())){
                        b.performClick();return b.isChecked();
                    }
                    return false;
                });
                until(()->{
                    for(View v:views())if(v instanceof ImageView image &&
                            label.equals(image.getContentDescription()) && image.getDrawable()!=null
                            && image.getWidth()>0 && image.getHeight()>0)return true;
                    return false;
                });
            }
            until(()->{
                for(View v:views())if(v instanceof TextView text &&
                        activity.getString(R.string.support_message).contentEquals(text.getText()))
                    return cancelDialog();
                return false;
            });
            stage("native form");
            until(()->click(activity.getString(R.string.host_add_short)));
            String port=params.getString("port","");
            boolean fixture=port.matches("[0-9]{4,5}") && params.containsKey("testValue");
            automatic="yes".equals(params.getString("auto"));
            boolean keyLogin="yes".equals(params.getString("keyLogin"));
            boolean autoInstall=keyLogin || automatic;
            String name="Fixture-"+port;
            if(keyLogin){
                stage("switch to plain SSH and enable automatic installation");
                until(()->{
                    for(View v:views())if(v instanceof Spinner mode && mode.getCount()==3){
                        mode.setSelection(2);return true;
                    }
                    return false;
                });
                until(()->{
                    for(View v:views())if(v instanceof CheckBox b && activity.getString(R.string.auto_install).contentEquals(b.getText())
                            && !b.isChecked()){b.performClick();return true;}
                    return false;
                });
            }
            until(()->{
                List<EditText> fields=new ArrayList<>();
                for(View v:views())if(v instanceof EditText field && field.getRootView()!=activity.getWindow().getDecorView())fields.add(field);
                if(fields.size()!=4)return false;
                fields.get(0).setText("10.0.2.2");fields.get(1).setText("android");fields.get(2).setText("65536");
                accept();
                if(fields.get(2).getError()==null)return false;
                if(!fixture){for(View v:views())if(v.getId()==android.R.id.button2)return v.performClick();return false;}
                CheckBox install=null;
                for(View v:views())if(v instanceof CheckBox b && activity.getString(R.string.auto_install).contentEquals(b.getText()))
                    install=b;
                if(install==null || !install.isChecked())throw new AssertionError("install default");
                if(!autoInstall)install.performClick();
                fields.get(2).setText(port);fields.get(3).setText(name);return accept();
            });
            stage("terminal input");
            runOnMainSync(this::inputTest);
            stage("scrolling");runOnMainSync(this::scrollTest);
            stage("terminal parser");
            TerminalPane.Buffer sample=new TerminalPane.Buffer(new TerminalPane.Listener(){
                public void write(byte[] data){}
                public void resize(int w,int h){}
                public void copy(){}
                public void paste(){}
                public void modifiersConsumed(){}
            });
            byte[] bytes="\033[31mRED\033[0m 中文\r\n123\rOK".getBytes(StandardCharsets.UTF_8);
            for(byte b:bytes)sample.append(new byte[]{b});
            if(!sample.text().contains("RED 中文") || !sample.text().contains("OK3"))throw new AssertionError();
            if(fixture){
                stage("open");
                until(()->click(name));
                password();
                stage("verify fixture host");
                until(()->click(activity.getString(R.string.trust)));
                if(!autoInstall){
                    stage("approve fixture install");
                    until(()->click(activity.getString(R.string.install)));
                }
                stage("wait for shell");
                until(()->contains("test session") && activity.pane.getWidth()>0);
                String profile=activity.current.host.optString("id");
                if(activity.credentials.has(profile)!=automatic)throw new AssertionError("opt in");
                if(!"robotou".equals(activity.current.mode) || activity.current.remote.isEmpty()
                        || activity.current.host.optBoolean("autoInstall")!=autoInstall)throw new AssertionError("robotou mode");
                if(keyLogin){
                    stage("keyboard");
                    captureTerminal("fixture-terminal.png");
                    runOnMainSync(this::keyboardTest);
                    tapKeyboard();
                    passwordPrompt();
                    features();
                    switching();
                    keyLogin(profile);
                }
                if("yes".equals(params.getString("stream"))){
                    stage("stream");
                    runOnMainSync(()->activity.pane.type("stream\r"));
                    until(()->contains("stream-complete"));
                    if(!activity.current.buffer.text().contains("tick-120")
                        ||activity.current.buffer.text().contains("tick-1\n"))throw new AssertionError("scrollback limit");
                    stage("stream done");
                }
                runOnMainSync(()->activity.pane.type("run\r"));
                until(()->contains("started"));
                String label=activity.current.label();
                if(automatic){
                    stage("unexpected loss");
                    until(()->activity.current.waiting()||activity.current.automatic);
                    stage("auto-resume");
                    until(()->activity.current.state.equals("online")&&contains("finished"));
                    runOnMainSync(()->activity.pane.type("check\r"));
                    until(()->contains("connected"));
                    stage("stop retries");
                    runOnMainSync(()->activity.pane.type("cut\r"));
                    until(()->activity.current.waiting() && click(activity.getString(R.string.stop_retry)));
                    Thread.sleep(5200);
                    if(!activity.current.state.equals("offline"))throw new AssertionError("retry after stop");
                    stage("manual reopen with saved login");
                }
                stage("disconnect");
                runOnMainSync(()->{activity.detach(activity.current);activity.finish();});
                Thread.sleep(automatic?1000:8500);
                stage("reopen");
                launch();
                until(()->click(label));
                if(!automatic&&!keyLogin)password();
                stage("resume");
                until(()->contains("finished"));
                if(activity.current.host.optBoolean("autoInstall")!=autoInstall)
                    throw new AssertionError("saved install setting");
                runOnMainSync(()->activity.pane.type("check\r"));
                until(()->contains("connected"));
                result.putString("session","offline output and input verified");
                NativeActivity.Tab tab=activity.current;
                if(!automatic)endSession(tab,keyLogin);
                else runOnMainSync(()->activity.detach(tab));
                if(automatic){
                    stage("remove saved credential");
                    runOnMainSync(()->activity.clearCredentials(tab.host));
                    if(activity.credentials.has(profile))throw new AssertionError("still saved");
                    until(()->click(label));
                    until(()->{
                        for(View v:views())if(v instanceof EditText f && activity.getString(R.string.password).contentEquals(f.getHint()==null?"":f.getHint())){
                            for(View b:views())if(b.getId()==android.R.id.button2)return b.performClick();
                        }
                        return false;
                    });
                    result.putString("automatic","saved login, interruption, stop, reopen and removal verified");
                }
            }
            result.putString("native","ok");finish(-1,result);
        }catch(Throwable e){result.putString("failure",step+" "+e.getClass().getSimpleName());finish(0,result);}
    }
}
