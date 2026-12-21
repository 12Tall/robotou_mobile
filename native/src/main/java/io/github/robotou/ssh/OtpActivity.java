package io.github.robotou.ssh;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.palette;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Device-only authenticator. No intent extras, host association or automatic SSH input. */
public final class OtpActivity extends Activity {
    private static final int CAMERA=1,IMPORT=2,EXPORT=3;
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Codes adapter=new Codes();
    private final List<OtpEntry> visible=new ArrayList<>();
    private final Map<OtpEntry,OtpDetails> details=new IdentityHashMap<>();
    private List<OtpEntry> entries=Collections.emptyList();
    private OtpStore store;
    private ListView list;
    private EditText filter;
    private TextView empty;
    private Button add,load,export;
    private ProgressBar progress;
    private boolean ready,busy;
    private AlertDialog scanner,dialog;
    private byte[] pendingExport;

    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(Appearance.localized(base));
    }
    @Override protected void onCreate(Bundle state){
        setTheme(palette.style);
        super.onCreate(state);
        palette.window(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        store=new OtpStore(this);
        LinearLayout body=column();
        body.setFitsSystemWindows(true);
        body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        LinearLayout content=column();
        content.setPadding(dp(14),dp(4),dp(14),0);
        body.addView(content,MATCH_PARENT,MATCH_PARENT);
        LinearLayout head=new HandedRow(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹",this::finish);
        back.setTextSize(28);
        back.setContentDescription(getString(R.string.hosts));
        head.addView(back,dp(44),dp(52));
        TextView title=text(getString(R.string.otp_title),21,palette.ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        expand(head,title);
        content.addView(head);
        LinearLayout bar=new HandedRow(this);
        add=button(getString(R.string.otp_add),this::addMenu);
        load=button(getString(R.string.otp_import),()->pick(false));
        export=button(getString(R.string.otp_export),this::exportMenu);
        for(Button b:new Button[]{add,load,export}){
            b.setBackground(round(b==add?palette.highlight:palette.card));
            if(b==add)b.setTextColor(palette.bg);
            b.setSingleLine();
            b.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);
            p.setMargins(dp(3),dp(6),dp(3),dp(6));
            bar.addView(b,p);
        }
        content.addView(bar);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        content.addView(progress,MATCH_PARENT,dp(3));
        filter=input(R.string.otp_search,false);
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){refresh();}
        });
        content.addView(filter);
        empty=text("",15,palette.mute);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(16),dp(32),dp(16),dp(16));
        content.addView(empty);
        list=new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        list.setOnItemClickListener((parent,row,i,id)->copy(visible.get(i)));
        content.addView(list,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        setContentView(body);
        work(store::load,result->{
            entries=result;
            details.clear();
            ready=true;
            refresh();
        },R.string.otp_locked);
    }

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    private GradientDrawable round(int color){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(dp(10));
        return shape;
    }
    private void expand(LinearLayout row,View view){
        row.addView(view,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
    }
    private TextView text(String label,int size,int color){
        TextView v=new TextView(this);
        v.setText(label);v.setTextColor(color);v.setTextSize(size);
        return v;
    }
    private Button button(String label,Runnable action){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setText(label);b.setTextColor(palette.highlight);
        b.setPadding(dp(4),0,dp(4),0);
        b.setOnClickListener(v->action.run());
        return b;
    }
    private EditText input(int hint,boolean secret){
        EditText field=new EditText(this);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_DONE);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setTextSize(16);field.setHint(hint);
        return field;
    }
    private void toast(int message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}

    private void refresh(){
        String query=filter.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        for(OtpEntry entry:entries){
            OtpDetails info=details.computeIfAbsent(entry,OtpDetails::new);
            String search=entry.label()+" "+info.tags+" "+info.note;
            if(query.isEmpty()||search.toLowerCase(Locale.ROOT).contains(query))visible.add(entry);
        }
        visible.sort(Comparator.comparing(e->!details.get(e).pinned));
        filter.setVisibility(entries.isEmpty()?View.GONE:View.VISIBLE);
        empty.setVisibility(visible.isEmpty()?View.VISIBLE:View.GONE);
        empty.setText(!ready?(busy?R.string.loading:R.string.otp_locked):
                entries.isEmpty()?R.string.otp_empty:R.string.otp_no_results);
        adapter.notifyDataSetChanged();
        controls();
    }
    private void controls(){
        add.setEnabled(ready&&!busy);
        load.setEnabled(ready&&!busy);
        export.setEnabled(ready&&!busy&&!entries.isEmpty());
        export.setAlpha(export.isEnabled()?1f:0.5f);
        progress.setVisibility(busy?View.VISIBLE:View.INVISIBLE);
        list.setEnabled(!busy);
    }

    private <T> void work(Callable<T> task,Consumer<T> done,int failure){
        if(busy)return;
        busy=true;
        controls();
        WORKER.execute(()->{
            T result;
            try{result=task.call();}
            catch(Exception e){result=null;}
            T value=result;
            main.post(()->{
                if(isFinishing()||isDestroyed())return;
                busy=false;
                if(value==null){toast(failure);refresh();}
                else done.accept(value);
                controls();
            });
        });
    }
    private void save(List<OtpEntry> changed){
        work(()->{store.save(changed);return changed;},result->{
            entries=result;
            details.clear();
            if(filter.length()>0)filter.setText("");else refresh();
        },R.string.otp_save_error);
    }

    private final class Codes extends BaseAdapter {
        public int getCount(){return visible.size();}
        public OtpEntry getItem(int position){return visible.get(position);}
        public long getItemId(int position){return position;}
        public View getView(int position,View recycled,ViewGroup parent){
            CodeRow row=recycled instanceof CodeRow c?c:new CodeRow();
            row.bind(getItem(position));
            return row;
        }
    }
    private final class CodeRow extends HandedRow {
        final TextView label=text("",16,palette.ink),code=text("",26,palette.highlight),timer=text("",14,palette.mute);
        final Button menu=button("•••",this::actions);
        final OtpLogo logo=new OtpLogo(OtpActivity.this);
        final TextView caption=text("",13,palette.mute);
        OtpEntry item;
        long step=-1;
        CodeRow(){
            super(OtpActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setBackground(round(palette.card));
            setPadding(dp(12),dp(10),dp(6),dp(10));
            addView(logo,dp(42),dp(42));
            LinearLayout info=column();
            info.setPadding(dp(12),0,dp(6),0);
            label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            info.addView(label);
            caption.setSingleLine();
            caption.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(caption);
            code.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
            code.setSingleLine();
            code.setLetterSpacing(0.05f);
            code.setAutoSizeTextTypeUniformWithConfiguration(14,26,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            info.addView(code,MATCH_PARENT,dp(38));
            expand(this,info);
            timer.setMaxWidth(dp(88));
            timer.setGravity(Gravity.END);
            addView(timer);
            menu.setFocusable(false);
            addView(menu,dp(48),dp(48));
        }
        void actions(){if(!busy)manage(item);}
        void bind(OtpEntry value){
            item=value;step=-1;
            OtpDetails metadata=details.get(item);
            String name=(metadata.pinned?"★  ":"")+item.label();
            label.setText(name);
            label.setTextColor(metadata.pinned?palette.accent:palette.ink);
            logo.bind(item.issuer.isEmpty()?item.account:item.issuer,metadata.logo);
            String subtitle=metadata.tags;
            if(!metadata.note.isEmpty())subtitle+=(subtitle.isEmpty()?"":"  ·  ")+metadata.note;
            caption.setText(subtitle);
            caption.setVisibility(subtitle.isEmpty()?GONE:VISIBLE);
            menu.setContentDescription(getString(R.string.actions_for,item.label()));
            update(System.currentTimeMillis()/1000);
        }
        void update(long seconds){
            if(item.step(seconds)!=step){
                step=item.step(seconds);
                code.setText(item.code(seconds));
            }
            if(item.kind==OtpEntry.Kind.HOTP){
                timer.setText(getString(R.string.otp_counter,item.counter));
                timer.setTextColor(palette.mute);
            }else{
                long left=item.period-seconds%item.period;
                timer.setText(getString(R.string.otp_countdown,item.kind.name(),left));
                timer.setTextColor(left<=5?palette.accent:palette.mute);
            }
        }
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            long now=System.currentTimeMillis();
            for(int i=0;i<list.getChildCount();i++)((CodeRow)list.getChildAt(i)).update(now/1000);
            main.postDelayed(this,1000-now%1000);
        }
    };
    @Override protected void onResume(){super.onResume();tick.run();}
    @Override protected void onPause(){
        main.removeCallbacks(tick);
        if(scanner!=null){scanner.dismiss();scanner=null;}
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(dialog!=null)dialog.dismiss();
        clearExport();
        super.onDestroy();
    }

    private void copy(OtpEntry entry){
        if(busy)return;
        ClipData clip=ClipData.newPlainText("OTP",entry.code(System.currentTimeMillis()/1000));
        PersistableBundle extras=new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
        clip.getDescription().setExtras(extras);
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        if(Build.VERSION.SDK_INT<33)toast(R.string.copied);
    }

    private AlertDialog show(AlertDialog.Builder builder){
        dialog=builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        AlertDialog opened=dialog;
        opened.setOnDismissListener(d->{if(dialog==opened)dialog=null;});
        dialog.show();
        return dialog;
    }
    private void menu(String title,int[] options,Consumer<Integer> choose){
        String[] labels=new String[options.length];
        for(int i=0;i<options.length;i++)labels[i]=getString(options[i]);
        show(new HandedDialog(this).setTitle(title).setItems(labels,(d,i)->choose.accept(options[i]))
                .setNegativeButton(android.R.string.cancel,null));
    }
    private void confirm(String title,int warning,int action,Runnable yes){
        show(new HandedDialog(this).setTitle(title).setMessage(warning)
                .setPositiveButton(action,(d,i)->yes.run()).setNegativeButton(android.R.string.cancel,null));
    }
    private void form(int title,int action,LinearLayout fields,java.util.function.BooleanSupplier submit){
        ScrollView scroll=new ScrollView(this);
        fields.setPadding(dp(20),dp(8),dp(20),0);
        scroll.addView(fields);
        AlertDialog form=show(new HandedDialog(this).setTitle(title).setView(scroll)
                .setPositiveButton(action,null).setNegativeButton(android.R.string.cancel,null));
        form.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(submit.getAsBoolean())form.dismiss();});
    }

    private void addMenu(){
        int[] options=PairDialog.canScan(this)?
                new int[]{R.string.net_scan,R.string.otp_manual,R.string.otp_paste}:
                new int[]{R.string.otp_manual,R.string.otp_paste};
        menu(getString(R.string.otp_add),options,action->{
            if(action==R.string.net_scan)scan();
            else if(action==R.string.otp_manual)edit(null);
            else paste();
        });
    }
    private void scan(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);
            return;
        }
        scanner=QrCamera.open(this,value->value,this::parseText,()->toast(R.string.otp_camera));
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==CAMERA){
            if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)scan();
            else toast(R.string.otp_camera);
        }
    }
    private void paste(){
        LinearLayout box=column();
        EditText value=input(R.string.otp_uri,true);
        box.addView(value);
        form(R.string.otp_paste,R.string.otp_import,box,()->{
            parseText(value.getText().toString());
            return true;
        });
    }
    private void parseText(String text){
        work(()->OtpFiles.parse(text.getBytes(UTF_8)),this::preview,R.string.otp_invalid);
    }
    private void edit(OtpEntry original){
        LinearLayout box=column();
        EditText name=input(R.string.otp_name,false),secret=input(R.string.otp_secret,true);
        box.addView(name);
        if(original==null){
            box.addView(secret);
            box.addView(text("TOTP  ·  SHA1  ·  6  ·  30 s",14,palette.mute));
        }else name.setText(original.issuer.isEmpty()?original.account:original.issuer+":"+original.account);
        String initialName=name.getText().toString();
        OtpDetails metadata=new OtpDetails(original);
        EditText note=input(R.string.otp_note,false),tags=input(R.string.otp_tags,false);
        note.setSingleLine(false);
        note.setMaxLines(5);
        note.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        note.setText(metadata.note);
        tags.setText(metadata.tags);
        box.addView(note);
        box.addView(tags);
        CheckBox pin=new CheckBox(this);
        pin.setText(R.string.otp_pin);
        pin.setChecked(metadata.pinned);
        box.addView(pin);
        LogoPicker picker=new LogoPicker(box,name,metadata.logo);
        form(original==null?R.string.otp_manual:R.string.otp_edit,R.string.save,box,()->{
            if(busy)return false;
            String label=name.getText().toString().trim();
            if(label.isEmpty()){name.setError(getString(R.string.invalid_name));return false;}
            String logo=picker.value();
            if(logo==null)return false;
            try{
                OtpEntry base=original==null?OtpEntry.manual(label,secret.getText().toString())
                        :label.equals(initialName)?original:original.rename(label);
                OtpEntry edited=metadata.apply(base,note.getText().toString(),tags.getText().toString(),pin.isChecked(),logo);
                if(original!=null)replace(original,edited);
                else{
                    if(entries.stream().anyMatch(edited::sameKey)){toast(R.string.otp_duplicate);return false;}
                    List<OtpEntry> result=new ArrayList<>(entries);
                    result.add(edited);
                    save(result);
                }
                return true;
            }catch(IllegalArgumentException invalid){
                toast(original==null?R.string.otp_bad_key:R.string.invalid_name);
                return false;
            }
        });
    }
    private final class LogoPicker {
        final OtpLogo preview=new OtpLogo(OtpActivity.this);
        final Spinner options=new Spinner(OtpActivity.this);
        final EditText address=input(R.string.otp_address,false);
        final LinearLayout remote=column();
        final Button download=button(getString(R.string.otp_load_logo),this::download);
        final EditText name;
        final int custom=OtpLogo.BRANDS.length+1;
        String thumbnail;

        LogoPicker(LinearLayout box,EditText name,String saved){
            this.name=name;
            thumbnail=OtpLogo.custom(saved)?saved:null;
            List<String> labels=new ArrayList<>();
            labels.add(getString(R.string.otp_automatic));
            Collections.addAll(labels,OtpLogo.BRANDS);
            labels.add(getString(R.string.otp_custom));
            ArrayAdapter<String> adapter=new ArrayAdapter<>(OtpActivity.this,android.R.layout.simple_spinner_item,labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            options.setAdapter(adapter);
            options.setSelection(thumbnail!=null?custom:OtpLogo.brand(saved)+1);
            LinearLayout line=new LinearLayout(OtpActivity.this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0,dp(6),0,dp(6));
            line.addView(preview,dp(42),dp(42));
            line.addView(options,new LinearLayout.LayoutParams(0,dp(48),1));
            box.addView(line);
            address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            remote.addView(address);
            remote.addView(text(getString(R.string.otp_network_hint),13,palette.mute));
            remote.addView(download);
            box.addView(remote);
            options.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,View view,int i,long id){update();}
                public void onNothingSelected(AdapterView<?> parent){}
            });
            name.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable s){if(options.getSelectedItemPosition()==0)update();}
            });
            update();
        }
        String choice(){
            int i=options.getSelectedItemPosition();
            if(i==custom)return thumbnail==null?"":thumbnail;
            return i<=0?"":OtpLogo.BRANDS[i-1];
        }
        void update(){
            remote.setVisibility(options.getSelectedItemPosition()==custom?View.VISIBLE:View.GONE);
            preview.bind(name.getText().toString().split(":",2)[0].trim(),choice());
        }
        String value(){
            if(options.getSelectedItemPosition()==custom&&(thumbnail==null||address.length()>0)){
                address.setError(getString(R.string.otp_load_logo));
                return null;
            }
            return choice();
        }
        void download(){
            if(busy)return;
            String url=address.getText().toString().trim();
            try{OtpLogo.address(url);}
            catch(IllegalArgumentException invalid){address.setError(getString(R.string.otp_logo_error));return;}
            download.setEnabled(false);
            download.setText(R.string.loading);
            work(()->{
                try{return OtpLogo.download(url);}
                finally{
                    main.post(()->{
                        download.setEnabled(true);
                        download.setText(R.string.otp_load_logo);
                    });
                }
            },image->{
                if(!address.isAttachedToWindow()||!address.getText().toString().trim().equals(url))return;
                thumbnail=image;
                address.setText("");
                update();
            },R.string.otp_logo_error);
        }
    }
    private void preview(List<OtpEntry> incoming){
        List<OtpEntry> added=OtpFiles.additions(entries,incoming);
        if(added.isEmpty()){toast(R.string.otp_duplicate);return;}
        String[] labels=new String[added.size()];
        boolean[] selected=new boolean[added.size()];
        Arrays.fill(selected,true);
        for(int i=0;i<labels.length;i++){
            OtpEntry item=added.get(i);
            labels[i]=item.label()+"\n"+item.kind+" · "+item.algorithm+" · "+item.digits+" · "
                    +(item.kind==OtpEntry.Kind.HOTP?"#"+item.counter:item.period+" s");
        }
        show(new HandedDialog(this).setTitle(getString(R.string.otp_preview,added.size(),incoming.size()-added.size()))
                .setMultiChoiceItems(labels,selected,(d,i,on)->selected[i]=on)
                .setPositiveButton(R.string.otp_import,(d,index)->{
                    List<OtpEntry> changed=new ArrayList<>(entries);
                    for(int i=0;i<selected.length;i++)if(selected[i])changed.add(added.get(i));
                    if(changed.size()>entries.size())save(changed);
                }).setNegativeButton(android.R.string.cancel,null));
    }
    private void replace(OtpEntry old,OtpEntry replacement){
        List<OtpEntry> changed=new ArrayList<>(entries);
        if(replacement==null)changed.remove(old);
        else changed.set(changed.indexOf(old),replacement);
        save(changed);
    }
    private void manage(OtpEntry item){
        int[] options=item.kind==OtpEntry.Kind.HOTP&&item.counter<Long.MAX_VALUE?
                new int[]{R.string.copy,R.string.otp_next,R.string.otp_edit,R.string.otp_qr,R.string.delete}:
                new int[]{R.string.copy,R.string.otp_edit,R.string.otp_qr,R.string.delete};
        menu(item.label(),options,action->{
            if(action==R.string.copy)copy(item);
            else if(action==R.string.otp_edit)edit(item);
            else if(action==R.string.otp_next)
                confirm(item.label(),R.string.otp_advance,R.string.otp_next,()->replace(item,item.next()));
            else if(action==R.string.otp_qr)
                confirm(item.label(),R.string.otp_qr_warning,R.string.otp_qr,()->qr(item));
            else if(action==R.string.delete)
                confirm(item.label(),R.string.otp_delete,R.string.delete,()->replace(item,null));
        });
    }
    private void qr(OtpEntry item){
        work(()->{
            String uri=item.setupUri();
            if(uri.length()>2953)throw new IOException();
            BitMatrix matrix=new QRCodeWriter().encode(uri,BarcodeFormat.QR_CODE,640,640);
            int[] pixels=new int[640*640];
            for(int y=0;y<640;y++)for(int x=0;x<640;x++)pixels[y*640+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
            return Bitmap.createBitmap(pixels,640,640,Bitmap.Config.ARGB_8888);
        },bitmap->{
            ImageView image=new ImageView(this);
            image.setImageBitmap(bitmap);image.setAdjustViewBounds(true);
            show(new HandedDialog(this).setTitle(item.label()).setView(image).setPositiveButton(android.R.string.ok,null));
        },R.string.otp_qr_error);
    }

    private void exportMenu(){
        menu(getString(R.string.otp_export),new int[]{R.string.otp_encrypted,R.string.otp_plain},action->{
            if(action==R.string.otp_encrypted)password(null);
            else confirm(getString(R.string.otp_plain),R.string.otp_warning,R.string.otp_export,
                    ()->prepareExport(null));
        });
    }
    private void password(byte[] backup){
        boolean creating=backup==null;
        LinearLayout fields=column();
        EditText first=input(R.string.password_label,true),second=input(R.string.otp_repeat,true);
        fields.addView(first);
        if(creating)fields.addView(second);
        form(R.string.otp_encrypted,creating?R.string.otp_export:R.string.otp_import,fields,()->{
            Editable value=first.getText();
            if(creating&&(value.length()<8||!TextUtils.equals(value,second.getText()))){
                second.setError(getString(R.string.otp_mismatch));
                return false;
            }
            char[] pass=new char[value.length()];
            value.getChars(0,value.length(),pass,0);
            first.setText("");second.setText("");
            if(creating)prepareExport(pass);
            else work(()->{
                try{return OtpFiles.restore(backup,pass);}
                finally{Arrays.fill(pass,'\0');}
            },this::preview,R.string.otp_bad_password);
            return true;
        });
    }
    private void prepareExport(char[] password){
        work(()->{
            if(password==null)return OtpFiles.plain(entries);
            try{return OtpFiles.backup(entries,password);}
            finally{Arrays.fill(password,'\0');}
        },data->{pendingExport=data;pick(true);},R.string.otp_file_error);
    }
    private void clearExport(){
        if(pendingExport!=null)Arrays.fill(pendingExport,(byte)0);
        pendingExport=null;
    }
    private void pick(boolean write){
        Intent intent=new Intent(write?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE);
        if(write){
            boolean encrypted=OtpFiles.encrypted(pendingExport);
            intent.setType(encrypted?"application/octet-stream":"text/plain");
            intent.putExtra(Intent.EXTRA_TITLE,encrypted?"robotou.otp":"otpauth.txt");
        }else intent.setType("*/*");
        try{startActivityForResult(intent,write?EXPORT:IMPORT);}
        catch(ActivityNotFoundException|SecurityException e){clearExport();toast(R.string.otp_file_error);}
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=IMPORT&&request!=EXPORT)return;
        if(result!=RESULT_OK){clearExport();return;}
        Uri uri=data==null?null:data.getData();
        if(!ready||busy||uri==null||!"content".equals(uri.getScheme())){
            clearExport();toast(R.string.otp_file_error);return;
        }
        if(request==IMPORT){
            work(()->{
                try(InputStream in=getContentResolver().openInputStream(uri)){return OtpFiles.read(in);}
            },bytes->{
                if(OtpFiles.encrypted(bytes))password(bytes);
                else work(()->{
                    try{return OtpFiles.parse(bytes);}
                    finally{Arrays.fill(bytes,(byte)0);}
                },this::preview,R.string.otp_invalid);
            },R.string.otp_file_error);
        }else{
            byte[] bytes=pendingExport;
            pendingExport=null;
            if(bytes==null){toast(R.string.otp_file_error);return;}
            work(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    out.write(bytes);
                }finally{Arrays.fill(bytes,(byte)0);}
                return true;
            },ok->toast(R.string.otp_exported),R.string.otp_file_error);
        }
    }
}
