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

/** Test AVD only. Full UI suite requires API 29+. Discovery checks also run on API 28. */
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
    void until(BooleanSupplier predicate) throws InterruptedException {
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
    List<View> views(){
        List<View> all=new ArrayList<>();
        for(View w:WindowInspector.getGlobalWindowViews())collect(w,all);
        return all;
    }
    boolean click(String label){
        return click(views(),label);
    }
    private boolean clickOn(android.app.Activity page,String label){
        if(!page.hasWindowFocus())return false;
        List<View> shown=new ArrayList<>();
        collect(page.getWindow().getDecorView(),shown);
        return click(shown,label);
    }
    private boolean click(List<View> shown,String label){
        for(View v:shown)if(v instanceof TextView text && !(v instanceof EditText)&&label.contentEquals(text.getText())){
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
    private boolean keepsScreenOn(android.app.Activity owner){
        return (owner.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0;
    }
    private void setScreen(String option,boolean hold) throws Exception {
        until(()->click("⚙"));
        until(()->item(activity.getString(R.string.screen_awake)));
        until(()->item(option));
        until(()->activity.hasWindowFocus()&&keepsScreenOn(activity)==hold);
    }
    private void testScreenTimer() throws Exception {
        stage("screen timeout");
        setScreen(activity.getString(R.string.screen_minutes,1),true);
        Thread.sleep(8000);
        runOnMainSync(activity::onUserInteraction);
        Thread.sleep(54000);
        runOnMainSync(()->{
            if(!keepsScreenOn(activity))throw new AssertionError("idle timer was not extended");
        });
        Thread.sleep(7500);
        runOnMainSync(()->{
            if(keepsScreenOn(activity))throw new AssertionError("idle timer did not expire");
            activity.onUserInteraction();
            if(!keepsScreenOn(activity))throw new AssertionError("idle timer did not resume");
        });
        setScreen(activity.getString(R.string.screen_system),false);
    }
    private void toggleLayout(String menu) throws Exception {
        boolean before=HandedRow.enabled(activity);
        until(()->click(menu));
        if("•••".equals(menu))until(()->item(activity.getString(R.string.settings)));
        until(()->item(HandedRow.label(activity)));
        until(()->HandedRow.enabled(activity)!=before&&activity.hasWindowFocus());
        waitForIdleSync();
    }
    private boolean firstControl(String name){
        for(View v:views())if(v instanceof Button b&&name.contentEquals(b.getText())
                &&b.getParent() instanceof HandedRow row)return row.getChildAt(0)==b;
        return false;
    }
    private void checkOrientation(String screen){
        int expected=tablet()?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED:
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        if(activity.getRequestedOrientation()!=expected)throw new AssertionError(screen+" orientation");
    }
    private void testOrientation() throws Exception {
        stage("host and session orientation");
        until(()->activity.hasWindowFocus()&&(tablet()||activity.getResources().getConfiguration().orientation
                ==android.content.res.Configuration.ORIENTATION_PORTRAIT));
        runOnMainSync(()->{
            checkOrientation("hosts");
            for(String mode:new String[]{"plain","tmux",NativeActivity.ROBOTOU}){
                NativeActivity.Tab tab=new NativeActivity.Tab(new org.json.JSONObject(),UUID.randomUUID().toString(),mode);
                // Render a session without starting an SSH connection.
                tab.state="connecting";
                activity.open(tab);
                checkOrientation(mode);
                if(!keepsScreenOn(activity))throw new AssertionError("screen setting lost on "+mode);
            }
            activity.home();
            checkOrientation("return to hosts");
        });
    }
    private void testSessionChoices(){
        stage("host session display names");
        runOnMainSync(()->{
            String remote="robotou-phone-0123456789abcdef0123456789abcdef";
            var host=new org.json.JSONObject();
            NativeActivity.Tab old=new NativeActivity.Tab(host,"a",NativeActivity.ROBOTOU);
            NativeActivity.Tab other=new NativeActivity.Tab(new org.json.JSONObject(),"b",NativeActivity.ROBOTOU);
            NativeActivity.Tab fresh=new NativeActivity.Tab(host,"c",NativeActivity.ROBOTOU);
            old.remote=other.remote=remote;old.alias="工作台";other.alias="别的主机";
            var records=Arrays.asList(other,old,fresh);
            String saved=NativeActivity.savedName(records,fresh,remote);
            if(!old.alias.equals(saved)||NativeActivity.savedName(records,fresh,"unrelated")!=null)
                throw new AssertionError("match saved name by host and remote id");
            RobotouServer.Entry local=new RobotouServer.Entry(remote,1,"/work");
            RobotouServer.Entry shared=new RobotouServer.Entry("build",2,"/work");
            RobotouServer.Entry cleared=new RobotouServer.Entry("cleared",0,"/work");
            local.alias=saved;shared.alias="新名称";cleared.alias="";
            RobotouServer.Entry duplicate=new RobotouServer.Entry("stage",1,"/work");
            duplicate.alias=shared.alias;
            CharSequence[] labels=activity.sessionChoices("c",Arrays.asList(local,shared,cleared,duplicate));
            if(!labels[1].toString().startsWith("工作台\n…89abcdef · ")||
                    !labels[2].toString().startsWith("新名称\nbuild · ")||
                    !labels[3].toString().startsWith("cleared\n")||!remote.equals(local.name)||
                    !labels[4].toString().startsWith("新名称\nstage · ")||
                    !labels[4].toString().contains(activity.getString(R.string.remote_directory,"/work")))
                throw new AssertionError("session picker names");
        });
    }
    private void testHandedness() throws Exception {
        stage("left-handed hosts and Bluetooth");
        activity.getSharedPreferences("library",0).edit().remove("btKeyVibration").remove("padHoldSpeed")
                .remove("padDragLow").remove("padDragHigh").remove("padTouchpad").apply();
        if(HandedRow.enabled(activity))toggleLayout("⚙");
        setScreen(activity.getString(R.string.screen_system),false);
        testDialogHand();
        bluetoothPage();
        setScreen(activity.getString(R.string.screen_always),true);
        toggleLayout("⚙");
        runOnMainSync(()->{
            if(!firstControl(activity.getString(R.string.host_add_short)))throw new AssertionError("left add");
        });
        testDialogHand();
        bluetoothPage();
        if(!keepsScreenOn(activity))throw new AssertionError("foreground screen preference");
        setScreen(activity.getString(R.string.screen_system),false);
        toggleLayout("⚙");
        runOnMainSync(()->{
            if(firstControl(activity.getString(R.string.host_add_short)))throw new AssertionError("restore add");
        });
    }
    private void testDialogHand() throws Exception {
        stage("global dialog actions");
        runOnMainSync(()->activity.ask("Check","confirm",()->{}));
        until(()->{
            Button ok=null,cancel=null;
            for(View v:views())if(v instanceof Button b){
                if(v.getId()==android.R.id.button1)ok=b;
                if(v.getId()==android.R.id.button2)cancel=b;
            }
            if(ok==null||cancel==null||ok.getWidth()==0)return false;
            if((ok.getLeft()<cancel.getLeft())!=HandedRow.enabled(activity))
                throw new AssertionError("dialog button order "+ok.getParent()+" "+ok.getLeft()+" / "+cancel.getLeft());
            return cancel.performClick();
        });
    }
    void captureMirror(String name) throws Exception {
        Thread.sleep(400);
        android.graphics.Bitmap frame=getUiAutomation().takeScreenshot();
        try(var out=activity.openFileOutput(name+".png",0)){
            frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }finally{frame.recycle();}
    }
    private void toggleExperiments(boolean enable) throws Exception {
        stage("About · seven taps");
        until(()->click("⚙"));
        until(()->item(activity.getString(R.string.about_app)));
        until(()->{
            if(!BuildConfig.HAS_EXPERIMENTS){
                for(View v:views())if(v instanceof Button b&&BuildConfig.VERSION_NAME.contentEquals(b.getText())){
                    if(b.isClickable())throw new AssertionError("unexpected Play switch");
                    return accept();
                }
                return false;
            }
            if(!click(BuildConfig.VERSION_NAME))return false;
            for(int i=1;i<6;i++)if(!click(BuildConfig.VERSION_NAME))throw new AssertionError("version");
            if(NativeActivity.experiments(activity)==enable)throw new AssertionError("early toggle");
            if(!click(BuildConfig.VERSION_NAME))throw new AssertionError("seventh tap");
            return true;
        });
        until(()->activity.hasWindowFocus());
        runOnMainSync(()->{
            boolean expected=enable&&BuildConfig.HAS_EXPERIMENTS;
            if(NativeActivity.experiments(activity)!=expected)throw new AssertionError("toggle failed");
            for(int label:new int[]{R.string.tool_mirror,R.string.serial_title})
                if(views().stream().anyMatch(v->v instanceof Button b&&activity.getString(label).contentEquals(b.getText()))!=expected)
                    throw new AssertionError("incorrect entry visibility");
        });
    }
    // Only the GitHub build contains the serial console and its strings.
    private String serialLabel(String name){
        int id=activity.getResources().getIdentifier("serial_"+name,"string",activity.getPackageName());
        if(id==0)throw new AssertionError("Missing serial label "+name);
        return activity.getString(id);
    }
    private void serialPage(String pin) throws Exception {
        stage("Serial tools");
        if(pin!=null)captureMirror("tools");
        ActivityMonitor monitor=addMonitor("io.github.robotou.ssh.SerialActivity",null,false);
        until(()->click(activity.getString(R.string.serial_title)));
        android.app.Activity page=waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        if(page==null)throw new AssertionError("serial page");
        if(pin==null)until(()->keepsScreenOn(page)&&!keepsScreenOn(activity));
        boolean host=page.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_USB_HOST)
                &&page.getSystemService(android.hardware.usb.UsbManager.class)!=null;
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&serialLabel(host?"otg_help":"pc_help").contentEquals(t.getText())));
        runOnMainSync(()->{
            if(views().stream().anyMatch(v->v instanceof Button b&&"USB OTG".contentEquals(b.getText()))!=host)
                throw new AssertionError("OTG visibility");
        });
        if(pin!=null){
            if(host){
                until(()->click(page.getString(R.string.connect)));
                until(()->views().stream().anyMatch(v->v instanceof TextView t&&serialLabel("missing").contentEquals(t.getText())));
                until(()->click(serialLabel("pc")));
            }
            until(()->click(page.getString(R.string.connect)));
            until(()->{
                for(View v:views())if(v instanceof EditText field&&field.getHint()!=null){
                    if("192.168.1.10".contentEquals(field.getHint()))field.setText("10.0.2.2");
                    if("ABCD 1234 EF56 7890".contentEquals(field.getHint()))field.setText(pin);
                }
                return accept();
            });
            stage("Serial send");
            until(()->{
                for(View v:views())if(v instanceof EditText e&&serialLabel("hint").contentEquals(e.getHint())){
                    e.setText("status");
                    for(View b:views())if(b instanceof Button btn&&serialLabel("send").contentEquals(btn.getText())&&btn.isEnabled())
                        return btn.performClick();
                }
                return false;
            });
            until(()->views().stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains("TX › status")
                    &&t.getText().toString().contains("RX ‹ Ready")));
            captureMirror("serial");
            until(()->click(page.getString(R.string.disconnect)));
        }
        runOnMainSync(page::finish);
        until(()->activity.hasWindowFocus());
    }
    private boolean buttonShown(int label){
        return views().stream().anyMatch(v->v instanceof Button b&&activity.getString(label).contentEquals(b.getText()));
    }
    private void gamepadPage()throws Exception{
        stage("Bluetooth gamepad and tool visibility");
        runOnMainSync(()->{
            boolean bluetooth=activity.bluetoothTools();
            if(buttonShown(R.string.tool_bt)!=bluetooth||buttonShown(R.string.bt_game)!=bluetooth)
                throw new AssertionError("Bluetooth availability");
            for(int mask=0;mask<4;mask++){
                LinearLayout group=new LinearLayout(activity);
                activity.usbTools(group,(mask&1)!=0,(mask&2)!=0);
                if(group.getChildCount()!=(mask==0?0:1))throw new AssertionError("empty USB row");
                if(mask==0)continue;
                ViewGroup row=(ViewGroup)group.getChildAt(0);
                if(row.getChildCount()!=Integer.bitCount(mask))throw new AssertionError("USB buttons");
                for(int i=0;i<row.getChildCount();i++){
                    String label=activity.getString(mask==2||i==1?R.string.usb_game:R.string.usb_keys);
                    if(!label.contentEquals(((Button)row.getChildAt(i)).getText()))throw new AssertionError("USB label");
                }
            }
        });
        if(!activity.bluetoothTools())return;
        ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
        until(()->click(activity.getString(R.string.bt_game)));
        BluetoothInputActivity page=(BluetoothInputActivity)waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        if(page==null)throw new AssertionError("Bluetooth gamepad page");
        until(()->page.hasWindowFocus()&&buttonShown(R.string.bt_enable));
        runOnMainSync(()->{
            // Windows from the preceding Wi-Fi activity may still be animating out.
            List<View> shown=new ArrayList<>();
            collect(page.getWindow().getDecorView(),shown);
            if(shown.stream().noneMatch(GamepadView.class::isInstance)
                    ||shown.stream().anyMatch(InputDeck.class::isInstance)
                    ||shown.stream().anyMatch(v->v instanceof Button b&&page.getString(R.string.usb_check).contentEquals(b.getText())))
                throw new AssertionError("wrong controller");
            checkGamepad(page);
        });
        if("yes".equals(params.getString("capture")))captureMirror("bt-game");
        stage("Bluetooth gamepad help");
        until(()->clickOn(page,"?"));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&page.getString(R.string.bt_game_help).contentEquals(t.getText())));
        until(this::accept);
        stage("Bluetooth gamepad enable prompt");
        until(()->clickOn(page,page.getString(R.string.bt_enable)));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&page.getString(R.string.bt_role).contentEquals(t.getText())));
        if("yes".equals(params.getString("hidRegister")))checkRegistration(page,"gamepad");
        else until(this::cancelDialog);
        until(page::hasWindowFocus);
        runOnMainSync(page::finish);
        until(activity::hasWindowFocus);
    }
    // Opt-in for a dedicated emulator with Bluetooth enabled, permission granted and no paired hosts.
    private void checkRegistration(BluetoothInputActivity page,String role)throws Exception{
        stage("HID register and stop "+role);
        until(this::accept);
        until(()->{
            if(views().stream().anyMatch(v->v instanceof TextView t&&page.getString(R.string.bt_unavailable).contentEquals(t.getText())))
                throw new AssertionError("HID registration failed "+role);
            return page.hasWindowFocus()&&buttonShown(R.string.bt_devices);
        });
        until(()->click("■"));
        until(()->buttonShown(R.string.bt_enable));
    }
    private void usbPages() throws Exception {
        for(boolean game:new boolean[]{false,true}){
            stage(game?"USB gamepad":"USB keyboard");
            int label=game?R.string.usb_game:R.string.usb_keys;
            boolean available=UsbGadgetInput.probe(game)==label;
            runOnMainSync(()->{
                if(buttonShown(label)!=available)throw new AssertionError("USB availability mismatch");
            });
            if(!available)continue;
            ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
            until(()->click(activity.getString(game?R.string.usb_game:R.string.usb_keys)));
            BluetoothInputActivity page=(BluetoothInputActivity)waitForMonitorWithTimeout(monitor,6000);
            removeMonitor(monitor);
            if(page==null)throw new AssertionError("USB page");
            until(page::hasWindowFocus);
            BooleanSupplier checked=()->views().stream().anyMatch(v->v instanceof Button b&&b.isEnabled()
                    &&(page.getString(R.string.usb_check).contentEquals(b.getText())
                    ||page.getString(R.string.bt_enable).contentEquals(b.getText())));
            until(checked);
            runOnMainSync(()->{
                List<View> shown=views();
                if(shown.stream().anyMatch(GamepadView.class::isInstance)!=game||
                        shown.stream().anyMatch(InputDeck.class::isInstance)==game||
                        shown.stream().anyMatch(v->v instanceof EditText&&v.getContext()==page))
                    throw new AssertionError("USB deck");
                boolean unavailable=shown.stream().anyMatch(v->v instanceof TextView t&&
                        (page.getString(R.string.usb_missing).contentEquals(t.getText())||
                         page.getString(R.string.usb_denied).contentEquals(t.getText())||
                         page.getString(R.string.usb_failed).contentEquals(t.getText())));
                if(click(page.getString(R.string.usb_check))!=unavailable)
                    throw new AssertionError("USB availability");
                if(game)checkGamepad(page);
            });
            until(checked);
            if("yes".equals(params.getString("capture")))captureMirror(game?"usb-game":"usb-keys");
            until(()->click("?"));
            until(()->views().stream().anyMatch(v->v instanceof TextView t&&
                    t.getText().toString().contains(game?"/dev/hidg2":"/dev/hidg0 + /dev/hidg1")));
            until(this::accept);
            until(page::hasWindowFocus);
            runOnMainSync(page::finish);
            until(activity::hasWindowFocus);
        }
    }
    private static void stickEvent(View stick,int action,float x,float y){
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,action,x*stick.getWidth(),y*stick.getHeight(),0);
        try{stick.dispatchTouchEvent(event);}finally{event.recycle();}
    }
    private static void checkGamepad(BluetoothInputActivity page){
        List<byte[]> reports=new ArrayList<>();
        GamepadView pad=new GamepadView(page,(id,data)->{
            if(id!=HidReports.GAMEPAD)throw new AssertionError("gamepad routing");
            reports.add(data);
        },()->{});
        pad.measure(View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));
        pad.layout(0,0,1200,600);
        ArrayList<View> sticks=new ArrayList<>(),buttons=new ArrayList<>();
        for(String side:new String[]{"L","R"})
            pad.findViewsWithText(sticks,side,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        pad.findViewsWithText(buttons,"A",View.FIND_VIEWS_WITH_TEXT);
        View a=buttons.stream().filter(v->v instanceof Button b&&"A".contentEquals(b.getText())).findFirst().orElseThrow();
        a.performClick();
        if(!reports.isEmpty())throw new AssertionError("offline input");
        pad.online(true);
        stickEvent(sticks.get(0),MotionEvent.ACTION_DOWN,1,.5f);
        stickEvent(sticks.get(1),MotionEvent.ACTION_DOWN,.5f,0);
        a.performClick();
        stickEvent(sticks.get(0),MotionEvent.ACTION_CANCEL,0,0);
        stickEvent(sticks.get(1),MotionEvent.ACTION_UP,0,0);
        byte[][] expected={{0,0,127,0,0,0},{0,0,127,0,0,-127},{1,0,127,0,0,-127},
                {0,0,127,0,0,-127},{0,0,0,0,0,-127},new byte[6]};
        if(!Arrays.deepEquals(expected,reports.toArray()))throw new AssertionError("stick or button state");
    }
    private void networkPage(String pin) throws Exception {
        if(tablet())return;
        stage("network input");
        ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
        boolean mirror="yes".equals(params.getString("mirror"));
        until(()->click(activity.getString(mirror?R.string.tool_mirror:R.string.net_keys)));
        BluetoothInputActivity page=(BluetoothInputActivity)waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        if(page==null)throw new AssertionError("network page");
        if(pin==null)until(()->keepsScreenOn(page)&&!keepsScreenOn(activity));
        until(()->{
            List<EditText> fields=new ArrayList<>();
            for(View v:views())if(v instanceof EditText field && field.getContext()!=activity)fields.add(field);
            if(fields.size()!=2)return false;
            if(buttonShown(R.string.net_scan)!=page.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY))
                throw new AssertionError("camera visibility");
            fields.get(0).setText("127.0.0.1");
            fields.get(1).setText("1234");
            if(!accept()||fields.get(1).getError()==null)throw new AssertionError("invalid endpoint");
            return true;
        });
        if(pin!=null){
            for(String code:new String[]{(pin.startsWith("0")?"1":"0")+pin.substring(1),pin}){
                until(()->{
                    for(View v:views())if(v instanceof EditText field&&field.getHint()!=null){
                        if("192.168.1.10".contentEquals(field.getHint()))field.setText("10.0.2.2");
                        if("ABCD 1234 EF56 7890".contentEquals(field.getHint()))field.setText(code);
                    }
                    return accept();
                });
                if(!code.equals(pin)){
                    stage("network reject wrong pin");
                    until(()->views().stream().anyMatch(v->v instanceof TextView t&&page.getString(R.string.net_error).contentEquals(t.getText())));
                    until(()->click(page.getString(R.string.bt_devices)));
                }
            }
            stage("network input connected");
            if(mirror){
                stage("mirror visible");
                until(()->views().stream().anyMatch(v->v instanceof MirrorPanel panel&&panel.hasFrame()));
                if("yes".equals(params.getString("capture")))captureMirror("mirror");
                until(()->click("⌨"));
                if("yes".equals(params.getString("capture")))captureMirror("mirror-typing");
                until(()->click("#+="));
                until(()->click("ABC"));
            }else{
                until(()->views().stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains("10.0.2.2")&&t.getText().toString().endsWith(" ms")));
            }
            until(()->click("A")||click("a"));
            until(()->click(page.getString(R.string.bt_left)));
            Thread.sleep(200);
            if(mirror){
                runOnMainSync(page::onBackPressed);
                until(()->click("2×"));
                until(()->click("1×"));
                until(()->click("■"));
                until(()->views().stream().noneMatch(v->v instanceof MirrorPanel));
            }
        }else{
            until(()->click(page.getString(android.R.string.cancel)));
        }
        runOnMainSync(page::finish);
        until(()->activity.hasWindowFocus());
        checkOrientation("return from network");
    }
    private void bluetoothPage() throws Exception {
        stage("Bluetooth entry and orientation");
        runOnMainSync(()->{
            if(views().stream().anyMatch(v->v instanceof Button b&&activity.getString(R.string.bt_clip).contentEquals(b.getText())))
                throw new AssertionError("unexpected clipboard tool");
        });
        if(!activity.bluetoothTools()){
            runOnMainSync(()->{
                if(click(activity.getString(R.string.tool_bt)))throw new AssertionError("phone-only action");
            });
            return;
        }
        ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
        until(()->click(activity.getString(R.string.tool_bt)));
        BluetoothInputActivity page=(BluetoothInputActivity)waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        if(page==null)throw new AssertionError("Bluetooth page");
        until(()->page.hasWindowFocus()&&page.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        if("yes".equals(params.getString("hidRegister"))){
            until(()->click(page.getString(R.string.bt_enable)));
            checkRegistration(page,"keyboard and mouse");
        }
        // The first visit enables feedback and the left-handed visit restores the default.
        boolean wasEnabled=HandedRow.enabled(page);
        checkBluetoothAlias(page,wasEnabled);
        stage("quick key customization");
        until(()->click("⚡"));
        until(()->views().stream().anyMatch(v->v instanceof Button b&&b.getText().toString().endsWith("Ctrl+C")&&b.performLongClick()));
        until(()->{
            for(View v:views())if(v instanceof CheckBox box&&"Meta".contentEquals(box.getText())){
                box.setChecked(true);return accept();
            }
            return false;
        });
        stage("restore quick key");
        until(()->views().stream().anyMatch(v->v instanceof Button b&&"Ctrl+Meta+C".contentEquals(b.getText())&&b.performLongClick()));
        until(()->click(page.getString(R.string.reset)));
        until(()->views().stream().anyMatch(v->v instanceof Button b&&b.getText().toString().endsWith("Ctrl+C")));
        until(this::cancelDialog);
        until(page::hasWindowFocus);
        until(()->click("?"));
        stage("independent keyboard layouts");
        Keycaps previous=Keycaps.US;
        for(Keycaps next:new Keycaps[]{Keycaps.ZHUYIN,Keycaps.DE,Keycaps.US}){
            String layout=page.getString(R.string.key_layout,previous.title);
            until(()->click(layout));
            until(()->item(next.title));
            until(()->page.getSharedPreferences("library",0).getString("keycaps","").equals(next.name()));
            previous=next;
        }
        until(()->{
            Map<String,SeekBar> controls=new HashMap<>();
            for(View v:views())if(v instanceof SeekBar slider)controls.put((String)v.getTag(),slider);
            if(controls.size()<3)return false;
            SeekBar speed=controls.get("padHoldSpeed"),low=controls.get("padDragLow"),high=controls.get("padDragHigh");
            if(speed.getProgress()!=(wasEnabled?25:15)||low.getProgress()!=(wasEnabled?4:1)
                    ||high.getProgress()!=(wasEnabled?12:15))throw new AssertionError("saved pointer limits");
            if(!wasEnabled){
                low.setProgress(35);
                if(low.getProgress()!=15)throw new AssertionError("floor crossed ceiling");
                high.setProgress(2);
                if(high.getProgress()!=15)throw new AssertionError("ceiling crossed floor");
            }
            speed.setProgress(wasEnabled?15:25);
            low.setProgress(wasEnabled?1:4);
            high.setProgress(wasEnabled?15:12);
            var prefs=page.getSharedPreferences("library",0);
            if(prefs.getInt("padHoldSpeed",0)!=(wasEnabled?100:150)
                    ||prefs.getInt("padDragLow",0)!=(wasEnabled?5:20)
                    ||prefs.getInt("padDragHigh",0)!=(wasEnabled?75:60))throw new AssertionError("pointer settings");
            return true;
        });
        if(!wasEnabled&&"yes".equals(params.getString("capture")))captureMirror("drag-speed");
        if(BluetoothInputActivity.hasVibration(page))until(()->{
            for(View v:views())if(v instanceof CheckBox box&&page.getString(R.string.bt_key_vibration).contentEquals(box.getText())){
                if(box.isChecked()!=wasEnabled)throw new AssertionError("vibration preference");
                box.performClick();
                if(page.getSharedPreferences("library",0).getBoolean("btKeyVibration",wasEnabled)==wasEnabled)
                    throw new AssertionError("vibration not saved");
                return true;
            }
            return false;
        });
        until(this::accept);
        until(page::hasWindowFocus);
        if(!wasEnabled)checkContinuousPointer(page);
        runOnMainSync(()->{
            InputDeck current=(InputDeck)views().stream().filter(InputDeck.class::isInstance).findFirst().orElseThrow();
            if(current.touchpad()!=wasEnabled||!click(page.getString(wasEnabled?R.string.pad_drag:R.string.pad_touchpad))
                    ||current.touchpad()==wasEnabled||page.getSharedPreferences("library",0).getBoolean("padTouchpad",wasEnabled)==wasEnabled)
                throw new AssertionError("pointer mode preference");
            if(page.getRequestedOrientation()!=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                throw new AssertionError("landscape lock");
            List<byte[]> reports=new ArrayList<>();
            boolean left=HandedRow.enabled(page);
            for(String label:new String[]{"#+=","{","ABC"}){
                List<View> controls=new ArrayList<>();
                collect(page.getWindow().getDecorView(),controls);
                if(controls.stream().noneMatch(v->v instanceof Button b&&label.contentEquals(b.getText())&&v.performClick()))
                    throw new AssertionError("Bluetooth control "+label);
            }
            if(keepsScreenOn(activity)||keepsScreenOn(page)!=left)throw new AssertionError("foreground only");
            int[] taps={0};
            View probe=new View(page){
                @Override public boolean performHapticFeedback(int effect){
                    if(effect!=android.view.HapticFeedbackConstants.KEYBOARD_TAP)throw new AssertionError("effect");
                    taps[0]++;return true;
                }
            };
            Runnable feedback=()->page.keyFeedback(probe);
            int perPress=wasEnabled||!BluetoothInputActivity.hasVibration(page)?0:1;
            InputDeck deck=new InputDeck(page,(id,data)->reports.add(data),feedback);
            deck.syncOrder();
            deck.findViewWithTag(6).performClick();
            if(!reports.isEmpty()||taps[0]!=0)throw new AssertionError("offline input");
            if(deck.shortcut(0x106)||!reports.isEmpty())throw new AssertionError("offline shortcut");
            deck.online(true);
            if(!deck.shortcut(0x106)||!deck.shortcut(0x42b)||deck.shortcut(-1)||
                    !Arrays.deepEquals(new byte[][]{HidReports.key(1,6),new byte[8],
                            HidReports.key(4,43),new byte[8]},reports.toArray()))
                throw new AssertionError("shortcut reports");
            reports.clear();taps[0]=0;
            checkCapsAndShift(deck,reports);
            if(taps[0]!=6*perPress)throw new AssertionError("keyboard vibration "+taps[0]);
            checkPhysicalKeys(deck,reports);
            reports.clear();
            deck.findViewWithTag(-1).performClick();
            deck.findViewWithTag(6).performClick();
            if(reports.size()!=3||!Arrays.equals(reports.get(1),HidReports.key(1,6))||
                    !Arrays.equals(reports.get(2),new byte[8]))throw new AssertionError("Ctrl+C");
            deck.findViewWithTag(HidKeyboard.FN).performClick();
            checkPhysicalKeys(deck,reports);
            deck.findViewWithTag(58).performClick();
            if(!Arrays.equals(reports.get(reports.size()-2),HidReports.key(0,58)))throw new AssertionError("F1");
            deck.symbols(true);
            checkPhysicalKeys(deck,reports);
            deck.findViewWithTag(HidKeyboard.encode('{')).performClick();
            if(!Arrays.equals(reports.get(reports.size()-2),HidReports.key(2,47)))throw new AssertionError("symbols");
            deck.symbols(false);
            for(Keycaps layout:Keycaps.values()){
                deck.keycaps(layout);
                checkPhysicalKeys(deck,reports);
                if((deck.findViewWithTag(100)!=null)!=layout.iso())throw new AssertionError("ISO key");
                Button q=deck.findViewWithTag(20);
                if(!layout.label(20,false,false,false).contentEquals(q.getText()))throw new AssertionError(layout);
                reports.clear();
                q.performClick();
                if(!Arrays.equals(reports.get(0),HidReports.key(0,20)))throw new AssertionError("physical mapping");
            }
            deck.keycaps(Keycaps.US);
            reports.clear();
            View pad=deck.getChildAt(left?0:2);
            taps[0]=0;
            pad.performClick();
            if(taps[0]!=perPress)throw new AssertionError("pad vibration");
            if(!Arrays.equals(reports.get(0),HidReports.mouse(1,0,0,0))||
                    !Arrays.equals(reports.get(1),new byte[4]))throw new AssertionError("click");

            taps[0]=0;
            deck.touchpad(true);
            middleWheel(deck,reports);
            taps[0]=0;
            twoHands(deck,reports);
            deck.reset();
            if(taps[0]!=6*perPress)throw new AssertionError("vibration on drag "+taps[0]);
            taps[0]=0;
            if(!Arrays.equals(reports.get(reports.size()-1),new byte[4]))throw new AssertionError("mode release");
            if(views().stream().anyMatch(v->v instanceof Button b&&page.getString(R.string.bt_clip).contentEquals(b.getText())))
                throw new AssertionError("Bluetooth clipboard action");
            page.finish();
        });
        until(()->activity.hasWindowFocus()&&activity.getResources().getConfiguration().orientation
                ==android.content.res.Configuration.ORIENTATION_PORTRAIT);
        checkOrientation("return from Bluetooth");
    }
    private void checkBluetoothAlias(BluetoothInputActivity page,boolean restore) throws Exception {
        android.bluetooth.BluetoothAdapter adapter=page.getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
        if(adapter==null)return;
        stage("local Bluetooth device name");
        // A synthetic address exercises local UI and storage without pairing or contacting a host.
        String address="02:00:00:00:00:42";
        var names=page.getSharedPreferences("btDeviceNames",0);
        if(!restore)names.edit().remove(address).apply();
        runOnMainSync(()->page.renameDevice(adapter.getRemoteDevice(address)));
        until(()->{
            for(View v:views())if(v instanceof EditText field&&page.getString(R.string.name_default).contentEquals(field.getHint())){
                if(!(restore?"书房 PC":"").contentEquals(field.getText()))throw new AssertionError("alias not restored");
                field.setText(restore?"   ":"  书房 PC  ");
                return accept();
            }
            return false;
        });
        until(page::hasWindowFocus);
        if(!Objects.equals(restore?null:"书房 PC",names.getString(address,null)))throw new AssertionError("alias storage");
    }
    private void checkPhysicalKeys(InputDeck deck,List<byte[]> reports){
        int exact=View.MeasureSpec.EXACTLY;
        deck.measure(View.MeasureSpec.makeMeasureSpec(960,exact),View.MeasureSpec.makeMeasureSpec(420,exact));
        deck.layout(0,0,960,420);
        View up=deck.findViewWithTag(82),down=deck.findViewWithTag(81);
        if(Math.abs(up.getLeft()-down.getLeft())>2||deck.findViewWithTag(80).getLeft()>=down.getLeft()
                ||deck.findViewWithTag(79).getLeft()<=down.getLeft()
                ||((View)up.getParent()).getTop()>=((View)down.getParent()).getTop())
            throw new AssertionError("arrow positions");
        if(deck.findViewWithTag(40).getWidth()<down.getWidth()*1.5)throw new AssertionError("wide Enter");
        int previous=-1;
        for(int k:new int[]{74,77,75,78,40,80,82,81,79}){
            Button b=deck.findViewWithTag(k);
            if(k>=74&&k<=78){
                if(b.getLeft()<=previous)throw new AssertionError("navigation order");
                previous=b.getLeft();
            }
            reports.clear();
            if(b.getVisibility()!=View.VISIBLE||!b.performClick()||reports.size()!=2
                    ||!Arrays.equals(reports.get(0),HidReports.key(0,k))||!Arrays.equals(reports.get(1),new byte[8]))
                throw new AssertionError("navigation report "+k);
        }
    }
    private void checkContinuousPointer(BluetoothInputActivity page) throws Exception {
        stage("joystick without long press");
        List<byte[]> reports=new ArrayList<>();
        InputDeck[] fixture=new InputDeck[1];
        runOnMainSync(()->{
            InputDeck original=(InputDeck)views().stream().filter(InputDeck.class::isInstance).findFirst().orElseThrow();
            if(original.pointer.speed()!=150||original.pointer.low()!=20||original.pointer.high()!=60)
                throw new AssertionError("pointer limits not applied");
            InputDeck test=new InputDeck(page,(id,data)->reports.add(data),()->{});
            ViewGroup parent=(ViewGroup)original.getParent();
            original.setVisibility(View.GONE);
            parent.addView(test,original.getLayoutParams());
            test.online(true);
            fixture[0]=test;
        });
        InputDeck deck=fixture[0];
        View pad=deck.getChildAt(2);
        long start=android.os.SystemClock.uptimeMillis();
        float density=page.getResources().getDisplayMetrics().density;
        java.util.function.BiConsumer<Integer,Integer> touch=(action,offset)->runOnMainSync(()->{
            MotionEvent e=MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),action,
                    pad.getWidth()/2f+offset*density,pad.getHeight()/2f,0);
            pad.dispatchTouchEvent(e);e.recycle();
        });
        touch.accept(MotionEvent.ACTION_DOWN,0);
        touch.accept(MotionEvent.ACTION_MOVE,48);
        Thread.sleep(180);
        if("yes".equals(params.getString("capture")))captureMirror("keyboard-hold");
        touch.accept(MotionEvent.ACTION_MOVE,0);
        runOnMainSync(()->{
            if(reports.size()<3||reports.stream().anyMatch(d->d.length!=4||d[0]!=0||d[1]<=0||d[2]!=0||d[3]!=0))
                throw new AssertionError("no sustained movement");
            reports.clear();
        });
        Thread.sleep(80);
        runOnMainSync(()->{if(!reports.isEmpty())throw new AssertionError("center drift");});
        touch.accept(MotionEvent.ACTION_MOVE,-48);
        Thread.sleep(120);
        touch.accept(MotionEvent.ACTION_UP,-48);
        runOnMainSync(()->{
            if(reports.isEmpty()||reports.get(0)[1]>=0)throw new AssertionError("reverse");
            reports.clear();
        });
        Thread.sleep(80);
        runOnMainSync(()->{if(!reports.isEmpty())throw new AssertionError("movement after release");});
        for(boolean disconnect:new boolean[]{false,true}){
            touch.accept(MotionEvent.ACTION_DOWN,0);
            touch.accept(MotionEvent.ACTION_MOVE,40);
            Thread.sleep(120);
            runOnMainSync(()->{if(reports.isEmpty())throw new AssertionError("hold did not restart");});
            if(disconnect)runOnMainSync(()->{deck.online(false);deck.online(true);});
            else touch.accept(MotionEvent.ACTION_CANCEL,40);
            runOnMainSync(reports::clear);
            Thread.sleep(100);
            runOnMainSync(()->{if(!reports.isEmpty())throw new AssertionError("stale pointer movement");});
        }
        stage("touchpad strokes and mode switch");
        touch.accept(MotionEvent.ACTION_DOWN,0);
        touch.accept(MotionEvent.ACTION_MOVE,48);
        runOnMainSync(()->{deck.touchpad(true);reports.clear();});
        touch.accept(MotionEvent.ACTION_MOVE,32);
        touch.accept(MotionEvent.ACTION_UP,32);
        Thread.sleep(100);
        runOnMainSync(()->{if(!reports.isEmpty())throw new AssertionError("motion after switch");});
        touch.accept(MotionEvent.ACTION_DOWN,0);
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+100);
        touch.accept(MotionEvent.ACTION_MOVE,20);
        Thread.sleep(160);
        touch.accept(MotionEvent.ACTION_UP,20);
        runOnMainSync(()->{
            if(reports.size()!=1||reports.get(0)[0]!=0||Math.abs(reports.get(0)[1]-32)>1)
                throw new AssertionError("touchpad drift or incorrect distance");
            reports.clear();
        });
        touch.accept(MotionEvent.ACTION_DOWN,0);
        touch.accept(MotionEvent.ACTION_UP,0);
        touch.accept(MotionEvent.ACTION_DOWN,0);
        runOnMainSync(()->{
            long t=android.os.SystemClock.uptimeMillis();
            float x=pad.getWidth()/2f,y=pad.getHeight()/2f;
            MotionEvent stroke=MotionEvent.obtain(start,t,MotionEvent.ACTION_MOVE,x+2*density,y,0);
            stroke.addBatch(t+1,x+2*density,y+10*density,1,1,0);
            pad.dispatchTouchEvent(stroke);
            stroke.recycle();
            if(reports.size()!=5||!Arrays.equals(reports.get(2),HidReports.mouse(1,0,0,0))
                    ||!Arrays.equals(reports.get(3),HidReports.mouse(1,3,0,0))
                    ||reports.get(4)[0]!=1||reports.get(4)[1]!=0||Math.abs(reports.get(4)[2]-16)>1)
                throw new AssertionError("signature lost a corner");
            deck.touchpad(false);
            if(!Arrays.equals(reports.get(reports.size()-1),new byte[4]))throw new AssertionError("stuck button after switch");
            reports.clear();
        });
        touch.accept(MotionEvent.ACTION_UP,2);
        runOnMainSync(()->{
            if(!reports.isEmpty())throw new AssertionError("extra click after switch");
        });
        touch.accept(MotionEvent.ACTION_DOWN,0);
        touch.accept(MotionEvent.ACTION_UP,0);
        runOnMainSync(()->{
            if(reports.size()!=2||!Arrays.equals(reports.get(0),HidReports.mouse(1,0,0,0))
                    ||!Arrays.equals(reports.get(1),new byte[4]))throw new AssertionError("joystick tap");
            ViewGroup parent=(ViewGroup)deck.getParent();
            parent.removeView(deck);
            for(int i=0;i<parent.getChildCount();i++)if(parent.getChildAt(i) instanceof InputDeck d)d.setVisibility(View.VISIBLE);
        });
    }
    private void checkCapsAndShift(InputDeck deck,List<byte[]> reports){
        Button caps=deck.findViewWithTag(57),shift=deck.findViewWithTag(-2);
        Button letter=deck.findViewWithTag(4),number=deck.findViewWithTag(30);
        if(!"Caps".contentEquals(caps.getText())||!"Shift".contentEquals(shift.getText())
                ||!"a".contentEquals(letter.getText()))throw new AssertionError("distinct keys");
        caps.performClick();
        if(reports.size()!=2||!Arrays.equals(reports.get(0),HidReports.key(0,57))
                ||!Arrays.equals(reports.get(1),new byte[8]))throw new AssertionError("Caps usage");
        deck.leds(2);
        if(!caps.isSelected()||shift.isSelected()||!"A".contentEquals(letter.getText())
                ||!"1".contentEquals(number.getText()))throw new AssertionError("Caps state");
        shift.performClick();
        if(!shift.isSelected()||!caps.isSelected()||!"a".contentEquals(letter.getText())
                ||!"!".contentEquals(number.getText()))throw new AssertionError("Caps with Shift");
        letter.performClick();
        if(!Arrays.equals(reports.get(reports.size()-2),HidReports.key(2,4))
                ||shift.isSelected()||!caps.isSelected()||!"A".contentEquals(letter.getText()))
            throw new AssertionError("single Shift");
        deck.online(false);deck.online(true);
        if(caps.isSelected()||!"a".contentEquals(letter.getText()))throw new AssertionError("stale Caps");
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,1,1,0);
        shift.dispatchTouchEvent(down);down.recycle();
        for(int key:new int[]{4,5}){
            deck.findViewWithTag(key).performClick();
            if(!Arrays.equals(reports.get(reports.size()-2),HidReports.key(2,key)))
                throw new AssertionError("held Shift");
        }
        MotionEvent up=MotionEvent.obtain(now,now+150,MotionEvent.ACTION_UP,1,1,0);
        shift.dispatchTouchEvent(up);up.recycle();
        if(shift.isSelected()||!"a".contentEquals(letter.getText())
                ||!Arrays.equals(reports.get(reports.size()-1),new byte[8]))throw new AssertionError("release Shift");
    }
    private void middleWheel(InputDeck deck,List<byte[]> reports){
        int exact=View.MeasureSpec.EXACTLY;
        deck.measure(View.MeasureSpec.makeMeasureSpec(1200,exact),View.MeasureSpec.makeMeasureSpec(600,exact));
        deck.layout(0,0,1200,600);
        reports.clear();
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        fingers(deck,MotionEvent.ACTION_MOVE,299,0);
        fingers(deck,MotionEvent.ACTION_UP,299,0);
        if(!Arrays.deepEquals(new byte[][]{HidReports.mouse(4,0,0,0),new byte[4]},reports.toArray()))
            throw new AssertionError("middle click");
        reports.clear();
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        fingers(deck,MotionEvent.ACTION_MOVE,120,0);
        fingers(deck,MotionEvent.ACTION_MOVE,450,0);
        fingers(deck,MotionEvent.ACTION_UP,450,0);
        if(reports.size()!=2||reports.get(0)[3]<=0||reports.get(1)[3]>=0)
            throw new AssertionError("middle wheel direction");
        for(byte[] report:reports)if(report[0]!=0||report[1]!=0||report[2]!=0)
            throw new AssertionError("wheel must not click or move");
        reports.clear();
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        fingers(deck,MotionEvent.ACTION_CANCEL,300,0);
        if(!reports.isEmpty())throw new AssertionError("cancelled middle click");
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        deck.online(false);deck.online(true);reports.clear();
        fingers(deck,MotionEvent.ACTION_UP,300,0);
        if(!reports.isEmpty())throw new AssertionError("stale middle release");
    }
    private void twoHands(InputDeck deck,List<byte[]> reports){
        int exact=View.MeasureSpec.EXACTLY;
        deck.measure(View.MeasureSpec.makeMeasureSpec(1200,exact),View.MeasureSpec.makeMeasureSpec(600,exact));
        deck.layout(0,0,1200,600);
        int[] masks={1,4,2};
        int down=MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        int up=MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        for(int i=0;i<3;i++){
            int y=100+i*200,mask=masks[i];
            reports.clear();
            fingers(deck,MotionEvent.ACTION_DOWN,y,0);
            fingers(deck,down,y,700);
            fingers(deck,MotionEvent.ACTION_MOVE,y,850);
            fingers(deck,up,y,850);
            fingers(deck,down,y,700);
            fingers(deck,MotionEvent.ACTION_MOVE,y,450);
            fingers(deck,up,y,600);
            fingers(deck,MotionEvent.ACTION_UP,y,0);
            if(reports.size()!=5||!Arrays.equals(reports.get(0),HidReports.mouse(mask,0,0,0))
                    ||reports.get(1)[0]!=mask||reports.get(1)[1]*(HandedRow.enabled(activity)?-1:1)<=0||reports.get(2)[0]!=mask
                    ||reports.get(2)[1]*(HandedRow.enabled(activity)?-1:1)>=0||reports.get(3)[0]!=mask
                    ||reports.get(3)[1]*(HandedRow.enabled(activity)?-1:1)<=0||!Arrays.equals(reports.get(4),new byte[4]))
                throw new AssertionError("two-handed drag "+mask);
        }
        reports.clear();
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        fingers(deck,down,300,700);
        fingers(deck,MotionEvent.ACTION_POINTER_UP,300,700);
        fingers(deck,MotionEvent.ACTION_UP,300,-700);
        if(reports.size()!=2||!Arrays.equals(reports.get(1),new byte[4]))throw new AssertionError("extra tap");
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
        fingers(deck,down,300,700);
        fingers(deck,MotionEvent.ACTION_CANCEL,300,700);
        if(reports.size()!=4||!Arrays.equals(reports.get(3),new byte[4]))throw new AssertionError("cancel");
        fingers(deck,MotionEvent.ACTION_DOWN,300,0);
    }
    // Negative x means only pointer 1 remains after releasing the button first.
    private void fingers(InputDeck deck,int action,int y,int x){
        int count=x>0?2:1;
        MotionEvent.PointerProperties[] ids=new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[count];
        for(int i=0;i<count;i++){
            ids[i]=new MotionEvent.PointerProperties();
            ids[i].id=x<0?1:i;ids[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            coords[i]=new MotionEvent.PointerCoords();
            int pos=ids[i].id==0?65:910+Math.abs(x)/5;
            coords[i].x=HandedRow.enabled(activity)?1200-pos:pos;
            coords[i].y=ids[i].id==0?y:300;
            coords[i].pressure=1;
        }
        MotionEvent event=MotionEvent.obtain(100,150,action,count,ids,coords,0,0,1,1,0,0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try{deck.dispatchTouchEvent(event);}finally{event.recycle();}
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
        TerminalPane.Buffer input=new TerminalPane.Buffer(new TerminalPane.Listener(){
            public void write(byte[] bytes){sent.append(new String(bytes,StandardCharsets.UTF_8));}
            public void resize(int w,int h){}
            public void copy(){}
            public void paste(){}
            public void modifiersConsumed(){}
        });
        TerminalPane pane=new TerminalPane(activity,input);
        pane.key(KeyEvent.KEYCODE_MOVE_HOME,0);
        pane.key(KeyEvent.KEYCODE_MOVE_END,0);
        pane.toggleCtrl();pane.key(KeyEvent.KEYCODE_MOVE_HOME,0);
        pane.toggleShift();pane.key(KeyEvent.KEYCODE_MOVE_END,0);
        input.append("\033[?1h".getBytes(StandardCharsets.UTF_8));
        pane.key(KeyEvent.KEYCODE_MOVE_HOME,0);
        pane.key(KeyEvent.KEYCODE_MOVE_END,0);
        input.append("\033[?1l".getBytes(StandardCharsets.UTF_8));
        if(!"\033[H\033[F\033[1;5H\033[1;2F\033OH\033OF".contentEquals(sent))
            throw new AssertionError("Home/End sequences");
        sent.setLength(0);
        pane.toggleShift();
        pane.onCreateInputConnection(new android.view.inputmethod.EditorInfo()).commitText("a",1);
        pane.type("b");
        pane.toggleShift();pane.type("1");
        pane.toggleShift();pane.type(".");
        pane.toggleShift();pane.key(KeyEvent.KEYCODE_TAB,0);
        pane.toggleCtrl();pane.toggleShift();pane.key(KeyEvent.KEYCODE_DPAD_LEFT,0);
        pane.toggleCtrl();pane.type("c");
        DirectionPad pad=new DirectionPad(activity,code->pane.key(code,0));
        Button button=new Button(activity);
        button.setBackground(new DirectionIcon());
        button.layout(0,0,activity.dp(48),activity.dp(48));
        int[] taps={0};
        button.setOnClickListener(v->taps[0]++);
        int idle=padPixel(button,14);
        for(int[] event:new int[][]{
                {MotionEvent.ACTION_DOWN,0,0},{MotionEvent.ACTION_UP,24,50},
                {MotionEvent.ACTION_DOWN,0,100},{MotionEvent.ACTION_MOVE,128,110},
                {MotionEvent.ACTION_MOVE,192,120},{MotionEvent.ACTION_MOVE,224,220},{MotionEvent.ACTION_UP,224,230},
                {MotionEvent.ACTION_DOWN,0,300},{MotionEvent.ACTION_CANCEL,0,310},
                {MotionEvent.ACTION_DOWN,0,400},{MotionEvent.ACTION_UP,1,410}}){
            MotionEvent e=MotionEvent.obtain(0,event[2],event[0],activity.dp(event[1]),0,0);
            pad.onTouch(button,e);
            if(event[2]==110 && padPixel(button,14)==padPixel(button,-14))
                throw new AssertionError("no directional light");
            if((event[0]==MotionEvent.ACTION_CANCEL||event[0]==MotionEvent.ACTION_UP)
                    && padPixel(button,14)!=idle)throw new AssertionError("stuck press");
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
    private void checkGlyphWidth(TerminalPane.Buffer output){
        int size=40;
        android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(android.graphics.Typeface.MONOSPACE);
        paint.setTextSize(size);
        var renderer=new com.termux.view.TerminalRenderer(size,android.graphics.Typeface.MONOSPACE);
        var vt=new com.termux.terminal.TerminalEmulator(output,24,4,24,48,100,null);
        byte[] bytes=("\033[?25l田 A中B 0123\r\n中文终端 / robotou\r\n"+
                "┌───┐  Home  End\r\n└───┘  ✓  →").getBytes(StandardCharsets.UTF_8);
        vt.append(bytes,bytes.length);
        int cell=Math.round(renderer.getFontWidth());
        int height=renderer.getFontLineSpacing();
        android.graphics.Bitmap frame=android.graphics.Bitmap.createBitmap(cell*24,height*5,android.graphics.Bitmap.Config.ARGB_8888);
        try{
            frame.eraseColor(android.graphics.Color.BLACK);
            renderer.render(vt,new android.graphics.Canvas(frame),0,-1,-1,-1,-1,false);
            android.graphics.Rect natural=new android.graphics.Rect();
            paint.getTextBounds("田",0,1,natural);
            int left=cell*2,right=-1;
            for(int x=0;x<cell*2;x++)for(int y=0;y<height;y++){
                if((frame.getPixel(x,y)&0xffffff)==0)continue;
                left=Math.min(x,left);right=Math.max(x,right);
            }
            if("yes".equals(params.getString("capture"))){
                try(var out=activity.openFileOutput("fixture-font.png",0)){
                    frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                }catch(java.io.IOException e){throw new AssertionError(e);}
            }
            if(right<left||Math.abs(right-left+1-natural.width())>2)
                throw new AssertionError("CJK width "+(right-left+1)+" expected "+natural.width());
        }finally{frame.recycle();}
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
    private int padPixel(Button key,int offset){
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Rect bounds=key.getBackground().copyBounds();
        try{
            key.getBackground().setBounds(0,0,48,48);
            key.getBackground().draw(new android.graphics.Canvas(bitmap));
            return bitmap.getPixel(24+offset,24);
        }finally{key.getBackground().setBounds(bounds);bitmap.recycle();}
    }
    private Button padKey(int label){
        for(View v:views())if(v instanceof Button b && v.getParent() instanceof GridLayout
                && activity.getString(label).equals(v.getContentDescription()))return b;
        throw new AssertionError("missing pad key "+label);
    }
    private void directionPicker(boolean session) throws Exception {
        stage("direction picker");
        List<Integer> sent=new ArrayList<>();
        int[][] keys={{R.string.pad_up,0,-1,KeyEvent.KEYCODE_DPAD_UP},
                {R.string.pad_right,1,0,KeyEvent.KEYCODE_DPAD_RIGHT},
                {R.string.pad_down,0,1,KeyEvent.KEYCODE_DPAD_DOWN},
                {R.string.pad_left,-1,0,KeyEvent.KEYCODE_DPAD_LEFT}};
        for(int[] target:keys){
            runOnMainSync(()->{
                if(!session){DirectionPad.show(activity,sent::add);return;}
                for(View v:views())if(v.getBackground() instanceof DirectionIcon && v.performClick())return;
                throw new AssertionError("open pad");
            });
            waitForIdleSync();
            runOnMainSync(()->{
                Button center=padKey(android.R.string.cancel);
                for(int[] key:keys){
                    Button arrow=padKey(key[0]);
                    if(arrow.getWidth()<activity.dp(48)
                            || arrow.getLeft()-center.getLeft()!=key[1]*center.getWidth()
                            || arrow.getTop()-center.getTop()!=key[2]*center.getHeight())
                        throw new AssertionError("pad layout");
                }
                Button arrow=padKey(R.string.pad_right);
                int idle=padPixel(arrow,14);
                arrow.setPressed(true);
                if(padPixel(arrow,14)==idle)throw new AssertionError("press feedback");
            });
            if(session && "yes".equals(params.getString("capture"))){
                Thread.sleep(350);
                captureTerminal("fixture-pad.png");
            }
            runOnMainSync(()->{
                padKey(R.string.pad_right).setPressed(false);
                padKey(session?android.R.string.cancel:target[0]).performClick();
            });
            until(()->activity.hasWindowFocus());
            if(session)return;
            if(!sent.equals(Collections.singletonList(target[3])))throw new AssertionError("wrong direction "+sent);
            sent.clear();
        }
    }
    private static void padTouch(Button button,int action){
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,action,button.getWidth()*.8f,button.getHeight()*.5f,0);
        try{button.dispatchTouchEvent(event);}finally{event.recycle();}
    }
    private void holdDirections() throws Exception {
        stage("hold direction and release");
        List<Integer> sent=new ArrayList<>();
        Button[] key=new Button[1];
        for(boolean expanded:new boolean[]{true,false}){
            runOnMainSync(()->DirectionPad.show(activity,sent::add));
            until(()->padKey(R.string.pad_right).hasWindowFocus());
            runOnMainSync(()->{
                key[0]=padKey(R.string.pad_right);
                if(!expanded)key[0].setOnTouchListener(new DirectionPad(activity,sent::add));
                padTouch(key[0],MotionEvent.ACTION_DOWN);
            });
            Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+390L);
            int[] count={0};
            runOnMainSync(()->{
                count[0]=sent.size();
                if(count[0]<2||sent.stream().anyMatch(c->c!=KeyEvent.KEYCODE_DPAD_RIGHT))
                    throw new AssertionError("repeat "+sent);
                padTouch(key[0],expanded?MotionEvent.ACTION_UP:MotionEvent.ACTION_CANCEL);
            });
            Thread.sleep(210);
            runOnMainSync(()->{
                if(sent.size()!=count[0]||key[0].isPressed())throw new AssertionError("stuck direction");
                if(!expanded)padKey(android.R.string.cancel).performClick();
                sent.clear();
            });
            until(()->activity.hasWindowFocus());
        }
    }
    private void swipeDownOnPad() throws Exception {
        stage("swipe down above navigation");
        int[] point={-1,-1};
        runOnMainSync(()->{
            for(View v:views())if(v.getBackground() instanceof DirectionIcon){
                v.getLocationOnScreen(point);
                point[0]+=v.getWidth()/2;
                point[1]+=v.getHeight()/2+activity.dp(12);
                return;
            }
        });
        if(point[0]<0)throw new AssertionError("no pad");
        long start=android.os.SystemClock.uptimeMillis();
        int[] actions={MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP};
        for(int i=0;i<actions.length;i++){
            MotionEvent e=MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),actions[i],
                    point[0],point[1]+(i==0?0:activity.dp(33)),0);
            e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try{sendPointerSync(e);}finally{e.recycle();}
            Thread.sleep(30);
        }
        // The fixture echoes control characters. Confirm the shell received the arrow.
        for(int i=0;i<50;i++){
            boolean[] received={false};
            runOnMainSync(()->received[0]=contains("^[[B"));
            if(received[0])return;
            Thread.sleep(100);
        }
        throw new AssertionError("down arrow missed");
    }
    private void checkPadClearance(){
        for(View view:views())if(view.getBackground() instanceof DirectionIcon){
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.view.WindowInsets insets=view.getRootWindowInsets();
                int bottom=insets.getInsets(android.view.WindowInsets.Type.systemBars()|
                        android.view.WindowInsets.Type.systemGestures()|android.view.WindowInsets.Type.ime()|
                        android.view.WindowInsets.Type.displayCutout()).bottom;
                int[] pos=new int[2];view.getLocationInWindow(pos);
                int room=view.getRootView().getHeight()-bottom-pos[1]-view.getHeight();
                if(room<activity.dp(24))throw new AssertionError("pad clearance "+room);
            }
            return;
        }
        throw new AssertionError("no direction pad");
    }
    private void checkIconColor(ImageButton key,int color){
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(key.getWidth(),key.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        key.draw(new android.graphics.Canvas(bitmap));
        int ink=0;
        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++)
            if(bitmap.getPixel(x,y)==color)ink++;
        bitmap.recycle();
        if(ink<8)throw new AssertionError("icon not visible "+key.getContentDescription());
    }
    private ImageButton iconKey(View view,String name){
        if(!(view instanceof ImageButton key)||key.getDrawable()==null
                ||!name.equals(key.getContentDescription())||!name.equals(key.getTooltipText()))
            throw new AssertionError("missing icon "+name);
        checkIconColor(key,NativeActivity.palette.accent);
        return key;
    }
    private void globalTerminalSettings() throws Exception {
        stage("terminal font and size");
        until(()->activity.hasWindowFocus()&&click("⚙"));
        until(()->item(activity.getString(R.string.terminal_font)));
        until(()->{
            for(View v:views())if(v instanceof RadioButton b&&activity.getString(R.string.font_bold).contentEquals(b.getText())){
                b.performClick();
                return b.isChecked();
            }
            return false;
        });
        stage("save font size");
        until(()->{
            for(View v:views())if(v instanceof SeekBar size&&size.getMin()==9&&size.getMax()==26){
                size.setProgress(18);return accept();
            }
            return false;
        });
        until(()->activity.hasWindowFocus()&&TerminalFont.face(activity).isBold()&&TerminalFont.size(activity)==18);
        stage("cancel font reset");
        until(()->click("⚙"));until(()->item(activity.getString(R.string.terminal_font)));
        until(()->views().stream().anyMatch(v->v instanceof SeekBar b&&b.getProgress()==18)
                &&click(activity.getString(R.string.reset)));
        until(this::cancelDialog);
        until(()->activity.hasWindowFocus()&&TerminalFont.face(activity).isBold()&&TerminalFont.size(activity)==18);
        until(()->click("⚙"));until(()->item(activity.getString(R.string.terminal_font)));
        until(()->click(activity.getString(R.string.reset)));
        until(this::accept);
        until(()->activity.hasWindowFocus()&&TerminalFont.face(activity)==android.graphics.Typeface.MONOSPACE
                &&TerminalFont.size(activity)==14);
        stage("key order");
        until(()->activity.hasWindowFocus()&&click("⚙"));
        until(()->item(activity.getString(R.string.arrange_keys)));
        for(String key:new String[]{"/","."}){
            until(()->{
                for(View v:views())if(v instanceof Button b&&key.contentEquals(b.getText())&&
                    v.getRootView()!=activity.getWindow().getDecorView())return b.performClick();
                return false;
            });
        }
        until(this::accept);
        until(()->KeyOrder.load(activity.getSharedPreferences("library",0),false).get(0).equals("/"));
        until(()->activity.hasWindowFocus()&&click("⚙"));
        until(()->item(activity.getString(R.string.arrange_keys)));
        until(()->click(activity.getString(R.string.reset)));until(this::accept);
        until(()->KeyOrder.load(activity.getSharedPreferences("library",0),false).get(0).equals("."));
    }
    private void keyboardTest(){
        checkPadClearance();
        Button pad=null;
        Button esc=null,tab=null;
        for(View v:views())if(v instanceof Button b){
            if(b.getBackground() instanceof DirectionIcon)pad=b;
            if("Esc".contentEquals(b.getText()))esc=b;
            if("Tab".contentEquals(b.getText()))tab=b;
            if("⌨".contentEquals(b.getText()))throw new AssertionError("keyboard icon");
        }
        if(pad==null || !activity.pane.hasFocus())throw new AssertionError("pad");
        boolean mirrored=HandedRow.enabled(activity);
        if(esc==null||tab==null)throw new AssertionError("fixed keys missing");
        ViewGroup top=(ViewGroup)esc.getParent().getParent();
        ViewGroup start=(ViewGroup)top.getChildAt(mirrored?2:0);
        ViewGroup end=(ViewGroup)top.getChildAt(mirrored?0:2);
        Button home=(Button)start.getChildAt(1);
        if(!"Home".contentEquals(home.getText()))throw new AssertionError("Home text");
        ImageButton folder=views().stream().filter(v->v instanceof ImageButton
                &&activity.getString(R.string.remote_files).equals(v.getContentDescription()))
                .map(v->iconKey(v,activity.getString(R.string.remote_files))).findFirst().orElseThrow();
        if(!folder.isEnabled()||folder.getLeft()<=0)throw new AssertionError("folder action");
        ImageButton enter=iconKey(end.getChildAt(1),"Enter");
        if(start.getChildAt(0)!=esc||!"End".contentEquals(((Button)end.getChildAt(0)).getText())
                ||start.getLeft()<0||end.getLeft()<0||Math.max(start.getRight(),end.getRight())>top.getWidth())
            throw new AssertionError("fixed key layout");
        ViewGroup row=(ViewGroup)pad.getParent();
        if(Math.abs(pad.getLeft()+pad.getRight()-row.getWidth())>1)
            throw new AssertionError("centered pad");
        HorizontalScrollView modifiers=(HorizontalScrollView)row.getChildAt(mirrored?2:0);
        HorizontalScrollView shortcuts=(HorizontalScrollView)row.getChildAt(mirrored?0:2);
        HorizontalScrollView digits=(HorizontalScrollView)top.getChildAt(1);
        ViewGroup numbers=(ViewGroup)digits.getChildAt(0);
        int width=esc.getWidth();
        if(numbers.getChildCount()!=10||digits.getWidth()<width||pad.getWidth()!=width
                ||width>activity.dp(44)||width<activity.dp(30))throw new AssertionError("key size "+width);
        for(ViewGroup group:new ViewGroup[]{start,end,numbers,(ViewGroup)modifiers.getChildAt(0),(ViewGroup)shortcuts.getChildAt(0)})
            for(int i=0;i<group.getChildCount();i++)
                if(group.getChildAt(i).getWidth()!=width)throw new AssertionError("unequal shortcut widths");
        if(top.getWidth()>=activity.dp(320)&&digits.getWidth()<5*width)throw new AssertionError("too few digits");
        ViewGroup group=(ViewGroup)modifiers.getChildAt(0);
        Button shift=(Button)group.getChildAt(2);
        if(!"Shift".contentEquals(shift.getText()))throw new AssertionError("Shift text");
        if(group.getChildAt(0)!=tab||!"Ctrl".contentEquals(((Button)group.getChildAt(1)).getText())
                ||!"Alt".contentEquals(((Button)group.getChildAt(3)).getText()))
            throw new AssertionError("modifier order");
        for(HorizontalScrollView strip:new HorizontalScrollView[]{modifiers,shortcuts,digits}){
            strip.scrollTo(10000,0);
            if(strip.getChildAt(0).getWidth()>strip.getWidth() && strip.getScrollX()==0)
                throw new AssertionError("scroll");
            strip.scrollTo(0,0);
        }
        if(!home.performClick()||!click("End")||!enter.performClick())throw new AssertionError("session Home/End/Enter");
        if(!click("Alt")||!activity.pane.alt()||!click("Alt")||activity.pane.alt())
            throw new AssertionError("Alt toggle");
        if(!shift.performClick()||!shift.isSelected()||!activity.pane.shift())throw new AssertionError("shift on");
        if(shift.getCurrentTextColor()!=NativeActivity.palette.highlight)throw new AssertionError("shift color");
        if(!click("!")||activity.pane.shift()||shift.isSelected())throw new AssertionError("shift off");
        if(shift.getCurrentTextColor()!=NativeActivity.palette.accent)throw new AssertionError("shift color");
        float step=activity.dp(33);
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
        runOnMainSync(()->tapCell(activity.pane,1,1,false));
        until(()->activity.pane.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime()));
        waitForIdleSync();
        runOnMainSync(this::checkPadClearance);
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
        tapCell(pane,activity.current.buffer,col,row,cancel);
    }
    private void tapCell(TerminalPane pane,TerminalPane.Buffer buffer,int col,int row,boolean cancel){
        long start=android.os.SystemClock.uptimeMillis();
        float x=(col-0.5f)*pane.getWidth()/buffer.cols();
        float y=(row-0.35f)*pane.getHeight()/buffer.rows();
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
    private void selectionTouch(long start,int action,int col,int row){
        TerminalPane pane=activity.pane;
        TerminalPane.Buffer buffer=activity.current.buffer;
        MotionEvent event=MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),action,
                (col+0.5f)*pane.getWidth()/buffer.cols(),(row+0.5f)*pane.getHeight()/buffer.rows(),0);
        pane.dispatchTouchEvent(event);event.recycle();
    }
    private void selectText() throws Exception {
        stage("terminal text selection");
        runOnMainSync(()->{
            NativeActivity.Tab tab=new NativeActivity.Tab(new org.json.JSONObject(),UUID.randomUUID().toString(),"plain");
            tab.state="connecting";
            activity.open(tab);
        });
        until(()->activity.pane.getWidth()>0);
        long start=android.os.SystemClock.uptimeMillis();
        runOnMainSync(()->{
            activity.current.buffer.append("\033[?1000h\033[?1006hpre 中文\r\nnext line tail\r\nunused".getBytes(StandardCharsets.UTF_8));
            selectionTouch(start,MotionEvent.ACTION_DOWN,5,0);
        });
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+250);
        runOnMainSync(()->{
            if(!"中文".equals(activity.pane.selectedText()))throw new AssertionError("long press selection");
            selectionTouch(start,MotionEvent.ACTION_MOVE,3,1);
            selectionTouch(start,MotionEvent.ACTION_UP,3,1);
            if(!"中文\nnext".equals(activity.pane.selectedText()))throw new AssertionError("drag selection");
        });
        waitForIdleSync();
        runOnMainSync(()->{
            long adjust=android.os.SystemClock.uptimeMillis();
            selectionTouch(adjust,MotionEvent.ACTION_DOWN,4,0);
            selectionTouch(adjust,MotionEvent.ACTION_MOVE,0,0);
            selectionTouch(adjust,MotionEvent.ACTION_UP,0,0);
            if(!"pre 中文\nnext".equals(activity.pane.selectedText()))throw new AssertionError("start handle");
            selectionTouch(adjust,MotionEvent.ACTION_DOWN,4,2);
            selectionTouch(adjust,MotionEvent.ACTION_MOVE,9,2);
            selectionTouch(adjust,MotionEvent.ACTION_UP,9,2);
            if(!"pre 中文\nnext line".equals(activity.pane.selectedText()))throw new AssertionError("end handle");
        });
        Thread.sleep(600);
        runOnMainSync(()->{
            if(!click(activity.getString(android.R.string.copy)))throw new AssertionError("floating copy action");
        });
        waitForIdleSync();
        runOnMainSync(()->{
            android.content.ClipData clip=activity.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
            if(clip==null||!"pre 中文\nnext line".contentEquals(clip.getItemAt(0).getText())||activity.pane.selectedText()!=null)
                throw new AssertionError("copy selected text only");
        });
        long again=android.os.SystemClock.uptimeMillis();
        runOnMainSync(()->selectionTouch(again,MotionEvent.ACTION_DOWN,1,1));
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+250);
        runOnMainSync(()->{
            selectionTouch(again,MotionEvent.ACTION_UP,1,1);
            if(!"next".equals(activity.pane.selectedText()))throw new AssertionError("second selection");
            activity.current.buffer.append("\033[2;1Hlive".getBytes(StandardCharsets.UTF_8));
            if(!"next".equals(activity.pane.selectedText())||!activity.current.buffer.text().contains("live line"))
                throw new AssertionError("selection changed on live redraw");
        });
        Thread.sleep(550);
        runOnMainSync(()->{
            if(!click(activity.getString(R.string.select_line))||!"next line tail".equals(activity.pane.selectedText()))
                throw new AssertionError("whole line");
            activity.onBackPressed();
            if(activity.current==null||activity.pane.selectedText()!=null)throw new AssertionError("cancel selection");
            activity.current.buffer.append("sample line\r\n".repeat(120).getBytes(StandardCharsets.UTF_8));
        });
        long edge=android.os.SystemClock.uptimeMillis();
        runOnMainSync(()->selectionTouch(edge,MotionEvent.ACTION_DOWN,3,5));
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+200);
        runOnMainSync(()->selectionTouch(edge,MotionEvent.ACTION_MOVE,2,0));
        Thread.sleep(550);
        runOnMainSync(()->{
            if(activity.pane.rowsBack()<2)throw new AssertionError("edge autoscroll");
            selectionTouch(edge,MotionEvent.ACTION_UP,2,0);
            if(!click("Esc")||activity.pane.selectedText()!=null)throw new AssertionError("cancel with toolbar Esc");
        });
        stage("terminal search and copy");
        runOnMainSync(()->activity.dispatchKeyEvent(new KeyEvent(0,0,KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_F,0,KeyEvent.META_CTRL_ON|KeyEvent.META_SHIFT_ON)));
        findQuery("SAMPLE",120);
        runOnMainSync(()->activity.current.buffer.append("sample line\r\n".getBytes(StandardCharsets.UTF_8)));
        matchStep(R.string.find_prev,119,120);
        matchStep(R.string.find_next,120,120);
        until(()->views().stream().anyMatch(v->v instanceof Button b&&b.getRootView()!=activity.getWindow().getDecorView()
                &&activity.getString(R.string.copy).contentEquals(b.getText())&&b.performClick()));
        until(()->{
            var clip=activity.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
            return clip!=null&&"sample".contentEquals(clip.getItemAt(0).getText());
        });
        until(this::cancelDialog);
        until(activity::hasWindowFocus);
        runOnMainSync(activity::home);
    }
    private void findQuery(String needle,int total) throws Exception {
        until(()->{
            for(View v:views())if(v instanceof EditText f&&f.getHint()!=null&&
                    activity.getString(R.string.find_terminal).contentEquals(f.getHint())){
                f.setText(needle);return true;
            }
            return false;
        });
        waitMatches(total,total);
    }
    private void waitMatches(int index,int total)throws Exception{
        until(()->views().stream().anyMatch(v->v instanceof TextView label
                &&activity.getString(R.string.find_count,index,total).contentEquals(label.getText())));
    }
    private void matchStep(int description,int index,int total)throws Exception{
        until(()->views().stream().anyMatch(v->v instanceof Button b&&b.getContentDescription()!=null
                &&activity.getString(description).contentEquals(b.getContentDescription())&&b.performClick()));
        waitMatches(index,total);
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
        String url="https://example.org/charts/2026/results/preview.png?size=long&view=1";
        buffer.append(("图表 "+url+"\r\n").getBytes(StandardCharsets.UTF_8));
        tapCell(pane,buffer,8,1,true);
        tapCell(pane,buffer,8,1,false);
        tapCell(pane,buffer,2,2,false);
        if(sent.length()!=0)throw new AssertionError("plain text tap");
        // URLs, OSC 8 and image placeholders are ordinary terminal cells.
        String on="\033[?1049h\033[?1000h\033[?1006h\033[H";
        String label="https://example.org/help";
        String end="\033]8;;\007";
        buffer.append((on+"\033]8;id=docs;"+label+"\033\\查看详情"+end+" menu\r\n"+
                "https://a.co\r\n\033]8;;file:///etc/passwd\007local"+end).getBytes(StandardCharsets.UTF_8));
        tapCell(pane,buffer,2,1,false);
        tapCell(pane,buffer,4,2,false);
        if(!sent.toString().startsWith("\033[<0;"))throw new AssertionError("mouse over URL");
        sent.setLength(0);
        buffer.append(("\033[4;1H\033]8;;file:///tmp/shot%201.png\007[Image #1]"+end+"\r\n[Image #2]").getBytes(StandardCharsets.UTF_8));
        tapCell(pane,buffer,4,4,false);
        tapCell(pane,buffer,4,5,false);
        if(!sent.toString().startsWith("\033[<0;"))throw new AssertionError("mouse over image label");
        buffer.append("\033[?1006l\033[?1000l\033[?1049l".getBytes(StandardCharsets.UTF_8));
        sent.setLength(0);
        StringBuilder output=new StringBuilder();
        for(int i=0;i<1600;i++)output.append("line ").append(i).append("\r\n");
        buffer.append(output.toString().getBytes(StandardCharsets.UTF_8));
        // Drag only two more pixels after crossing touch slop. The history must
        // move even before another complete row passes the top of the view.
        long t=android.os.SystemClock.uptimeMillis();
        android.graphics.Bitmap[] frame=new android.graphics.Bitmap[2];
        for(int j=0;j<4;j++){
            int action=j==0?MotionEvent.ACTION_DOWN:j==3?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_MOVE;
            MotionEvent event=MotionEvent.obtain(t,t+j*30,action,90,j==0?220:300+2*j,0);
            pane.dispatchTouchEvent(event);event.recycle();
            if(j==1||j==2){
                frame[j-1]=android.graphics.Bitmap.createBitmap(480,620,android.graphics.Bitmap.Config.ARGB_8888);
                pane.draw(new android.graphics.Canvas(frame[j-1]));
            }
        }
        if(frame[0].sameAs(frame[1]))throw new AssertionError("history jumps by line");
        frame[0].recycle();frame[1].recycle();
        pane.jump(false);
        swipe(pane,210);
        if(pane.rowsBack()==0||!buffer.text().contains("line 0\n")||sent.length()!=0)throw new AssertionError("local scroll");
        pane.jump(true);
        tapCell(pane,buffer,2,2,false);
        if(sent.length()!=0)throw new AssertionError("history tap");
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
    private void splitSession(NativeActivity.Tab first,NativeActivity.Tab other)throws Exception{
        stage("split two live terminals");
        until(()->click("◫"));
        until(()->item(other.label()+"\n"+NativeActivity.address(other.host)));
        until(()->views().stream().filter(TerminalPane.class::isInstance).count()==2);
        TerminalPane left=activity.pane;
        int initial=left.getWidth();
        runOnMainSync(()->{
            View handle=views().stream().filter(v->v instanceof Button b&&"⋮".contentEquals(b.getText())).findFirst().orElseThrow();
            long time=android.os.SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
                MotionEvent event=MotionEvent.obtain(time,time+20,action,action==MotionEvent.ACTION_DOWN?10:150,50,0);
                handle.dispatchTouchEvent(event);event.recycle();
            }
        });
        until(()->left.getWidth()>initial);
        if("yes".equals(params.getString("capture"))){
            runOnMainSync(()->left.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime()));
            until(()->!left.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime()));
            runOnMainSync(()->left.type("report\r"));
            until(()->contains("Report ready"));
            captureMirror("split");
            runOnMainSync(()->left.type("\r"));
            until(()->contains("test session"));
        }
        stage("split input isolation");
        runOnMainSync(()->{
            if(!click("⋮"))throw new AssertionError("reset split");
            var input=left.onCreateInputConnection(new android.view.inputmethod.EditorInfo());
            left.toggleCtrl();
            TerminalPane right=(TerminalPane)views().stream().filter(v->v instanceof TerminalPane&&v!=left).findFirst().orElseThrow();
            View cell=(View)right.getParent();
            long time=android.os.SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                MotionEvent event=MotionEvent.obtain(time,time+10,action,50,150,0);
                cell.dispatchTouchEvent(event);event.recycle();
            }
            if(activity.current!=other||activity.pane!=right||right.ctrl()||input.commitText("stale",1))
                throw new AssertionError("input crossed terminals");
            activity.open(first);
            if(activity.pane!=left||left.ctrl())throw new AssertionError("restore focus");
            activity.onBackPressed();
        });
        until(()->activity.current==first&&views().stream().filter(TerminalPane.class::isInstance).count()==1);
        if(!other.state.equals("online"))throw new AssertionError("split disconnected");
    }
    private boolean editorColor(CodeField field,int offset,Syntax.Kind kind){
        var paint=new android.text.TextPaint();
        for(var span:field.getText().getSpans(offset,offset+1,android.text.style.CharacterStyle.class))
            span.updateDrawState(paint);
        return paint.getColor()==field.colors().color(kind,NativeActivity.palette);
    }
    private void testEditor()throws Exception{
        stage("new local document");
        until(()->click(activity.getString(R.string.text_editor)));
        until(()->item(activity.getString(R.string.new_item)));
        until(()->click(activity.getString(R.string.editor_plain)+" ▾"));
        until(()->item("Python"));
        CodeField[] box=new CodeField[1];
        String sample="def greet(name: str):\n    # UTF-8\n    return \"你好\" + name\n\n"+
                "class Profile:\n    active = True\n    score = 42\n\n"+
                "def show(user: Profile):\n    if user.active:\n        print(greet(user.name))\n";
        stage("live highlighting");
        until(()->{
            for(View v:views())if(v instanceof CodeField field&&field.hasWindowFocus()){
                box[0]=field;
                field.getText().append(sample);field.setSelection(4,9);
                return true;
            }
            return false;
        });
        CodeField field=box[0];
        until(()->editorColor(field,4,Syntax.Kind.FUNCTION));
        stage("switch editor colors");
        EditorColors original=Appearance.editorColors(activity);
        for(EditorColors scheme:EditorColors.values()){
            until(()->click("●●●"));
            if("yes".equals(params.getString("capture"))&&scheme==EditorColors.AURORA)captureMirror("editor-colors");
            until(()->item("●●●  "+activity.getString(scheme.label)));
            until(()->field.hasWindowFocus()&&field.colors()==scheme&&Appearance.editorColors(activity)==scheme
                    &&editorColor(field,4,Syntax.Kind.FUNCTION)&&editorColor(field,0,Syntax.Kind.KEYWORD));
            if("yes".equals(params.getString("capture")))captureMirror("editor-"+scheme.name());
        }
        Appearance.editorColors(activity,original);
        runOnMainSync(()->{
            if(field.getSelectionStart()!=4||field.getSelectionEnd()!=9||!sample.contentEquals(field.getText()))
                throw new AssertionError("selection changed");
            field.setSelection(field.length());
            if(!click("Tab"))throw new AssertionError("insert");
        });
        stage("undo and redo");
        until(()->(sample+"\t").contentEquals(field.getText())&&click("↶"));
        until(()->sample.contentEquals(field.getText())&&click("↷"));
        until(()->(sample+"\t").contentEquals(field.getText())&&click(activity.getString(R.string.editor_find)));
        stage("find in document");
        until(()->{
            for(View v:views())if(v instanceof EditText q&&q.hasFocus()&&q!=field){
                q.setText("你好");return click("↓");
            }
            return false;
        });
        until(()->field.getSelectionStart()==sample.indexOf("你好")&&field.getSelectionEnd()==sample.indexOf("你好")+2);
        runOnMainSync(()->click("×"));
        stage("turn off syntax and discard");
        until(()->click("Python ▾"));
        until(()->item(activity.getString(R.string.editor_plain)));
        until(()->field.hasWindowFocus()&&field.getText().getSpans(0,field.length(),android.text.style.CharacterStyle.class).length==0);
        until(()->click("×"));
        until(this::accept);
        until(activity::hasWindowFocus);
        if(android.os.Build.VERSION.SDK_INT>=29)testEditorSave(sample);
        runOnMainSync(()->activity.finish());
    }
    @android.annotation.TargetApi(29)
    private void testEditorSave(String sample)throws Exception{
        stage("save UTF-8 copy");
        var resolver=activity.getContentResolver();
        var values=new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"editor-"+UUID.randomUUID()+".txt");
        values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
        var uri=Objects.requireNonNull(resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values));
        var filter=new android.content.IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);filter.addDataType("*/*");
        var monitor=addMonitor(filter,new ActivityResult(android.app.Activity.RESULT_OK,new Intent().setData(uri)),true);
        try{
            until(()->click(activity.getString(R.string.text_editor)));
            until(()->item(activity.getString(R.string.new_item)));
            until(()->{
                for(View v:views())if(v instanceof CodeField field&&field.hasWindowFocus()){
                    field.setText(sample);
                    return click(activity.getString(R.string.editor_save_as));
                }
                return false;
            });
            until(()->monitor.getHits()==1&&activity.hasWindowFocus());
            try(var in=resolver.openInputStream(uri)){
                if(!Arrays.equals(sample.getBytes(StandardCharsets.UTF_8),PreviewContent.read(in,4096,false)))
                    throw new AssertionError("saved bytes");
            }
            stage("external text handler");
            Intent view=new Intent(Intent.ACTION_VIEW).setPackage(activity.getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_GRANT_READ_URI_PERMISSION);
            var pm=activity.getPackageManager();
            for(String mime:new String[]{"text/plain","text/markdown","text/x-python","application/json","application/xml"}){
                if(view.setDataAndType(uri,mime).resolveActivity(pm)==null)throw new AssertionError(mime);
            }
            for(String mime:new String[]{"image/png","application/octet-stream","application/pdf"}){
                if(view.setDataAndType(uri,mime).resolveActivity(pm)!=null)throw new AssertionError(mime);
            }
            if(view.setDataAndType(android.net.Uri.parse("https://example.org/x.txt"),"text/plain")
                    .resolveActivity(pm)!=null)throw new AssertionError("web link");
            var page=startActivitySync(view.setDataAndType(uri,"text/plain"));
            if(!(page instanceof TextFileActivity))throw new AssertionError("wrong handler");
            until(()->views().stream().anyMatch(v->v instanceof CodeField field&&field.hasWindowFocus()
                    &&sample.contentEquals(field.getText())));
            until(()->click("×"));
            until(page::isFinishing);
        }finally{
            removeMonitor(monitor);
            resolver.delete(uri,null,null);
        }
    }
    private void editGuide()throws Exception{
        stage("edit remote UTF-8 file");
        until(()->treeRow("guide.txt",true));
        until(()->item(activity.getString(R.string.edit_remote)));
        until(()->{
            for(View v:views())if(v instanceof EditText field&&"leaf preview".contentEquals(field.getText())){
                field.setText("# API reference\n\nGET /status\nGET /projects\nGET /search\n\n状态正常\n");
                return true;
            }
            return false;
        });
        until(()->click(activity.getString(R.string.review_changes)));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains("− leaf preview")
                &&t.getText().toString().contains("+ GET /status")));
        if("yes".equals(params.getString("capture")))captureMirror("edit-review");
        stage("commit reviewed SFTP edit");
        until(()->click(activity.getString(R.string.save)));
        until(()->views().stream().noneMatch(v->v instanceof EditText field&&field.getText().toString().contains("GET /status")));
        until(this::cancelDialog);
        until(activity::hasWindowFocus);
        until(()->treeRow("guide.txt",true));
        until(()->item(activity.getString(R.string.preview)));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains("状态正常")));
        until(this::cancelDialog);
        waitForIdleSync();until(this::cancelDialog);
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
        if(tablet())splitSession(first,other);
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
    private boolean clickSidebar(String title){
        View page=(View)activity.pane.getParent();
        ViewGroup workspace=(ViewGroup)page.getParent();
        View sidebar=workspace.getChildAt(workspace.indexOfChild(page)==0?1:0);
        List<View> children=new ArrayList<>();
        collect(sidebar,children);
        for(View child:children)if(child instanceof Button button&&title.contentEquals(button.getText()))
            return button.performClick();
        return false;
    }
    private void tabletTree() throws Exception {
        stage("tablet sidebar");
        runOnMainSync(()->{
            View page=(View)activity.pane.getParent();
            if(((ViewGroup)page.getParent()).getChildAt(0)!=page)throw new AssertionError("sidebar placement");
        });
        until(()->click("☰"));until(()->click("☰"));
        until(()->clickSidebar(activity.getString(R.string.files)));
        until(()->treeRow("docs",true));
        runOnMainSync(()->{
            if(!firstControl("↻"))throw new AssertionError("file tree refresh placement");
        });
        until(()->treeRow("guide.txt",false));
        if("yes".equals(params.getString("capture"))){
            runOnMainSync(()->activity.pane.type("report\r"));
            until(()->contains("Report ready"));
            captureTerminal("fixture-tree.png");
            runOnMainSync(()->activity.pane.type("\r"));
            until(()->contains("test session"));
        }else captureTerminal("fixture-tree.png");
        until(()->treeRow("guide.txt",true));
        stage("preview from tablet file tree");
        until(()->item(activity.getString(R.string.preview)));
        until(()->{
            for(View v:views())if(v instanceof TextView t&&"leaf preview".contentEquals(t.getText()))return cancelDialog();
            return false;
        });
        waitForIdleSync();
        until(this::cancelDialog);
        until(activity::hasWindowFocus);
        editGuide();
        until(()->treeRow("docs",true));
        until(()->!treeRow("guide.txt",false));
        // The file menu remembers its parent. Return to home for the clipboard upload.
        until(()->clickSidebar("~"));
        until(()->{
            for(View v:views())if(v instanceof TextView t && activity.getString(R.string.file_actions).contentEquals(t.getText()))
                return cancelDialog();
            return false;
        });
        until(()->clickSidebar(activity.getString(R.string.tabs)));
    }
    private void passwordPrompt() throws Exception {
        stage("masked password input");
        runOnMainSync(()->activity.pane.type("masked\r"));
        until(()->contains("test hidden input"));
        until(()->click("•••"));until(()->item(activity.getString(R.string.session_manage)));
        until(()->item(activity.getString(R.string.terminal_password)));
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
    private boolean previewControl(int label){
        String name=activity.getString(label);
        return views().stream().anyMatch(v->v.hasWindowFocus()&&name.equals(v.getContentDescription())&&v.isEnabled()&&v.performClick());
    }
    private static boolean near(int color,int rgb){
        for(int shift=0;shift<24;shift+=8)
            if(Math.abs((color>>shift&255)-(rgb>>shift&255))>12)return false;
        return true;
    }
    private void checkDocument(String file)throws Exception{
        android.webkit.WebView[] viewer={null};
        until(()->{
            for(View v:views())if(v instanceof android.webkit.WebView web&&v.hasWindowFocus()
                    &&web.getProgress()==100&&web.getContentHeight()>0){
                var settings=web.getSettings();
                if(settings.getJavaScriptEnabled()||settings.getAllowFileAccess()
                        ||settings.getAllowContentAccess()||!settings.getBlockNetworkLoads())
                    throw new AssertionError("viewer permissions");
                viewer[0]=web;return true;
            }
            return false;
        });
        var web=viewer[0];
        var found=new java.util.concurrent.atomic.AtomicInteger(-1);
        for(String needle:Arrays.asList(file.endsWith(".md")?"你好":"example","bad()","<h1>","**你好**")){
            found.set(-1);
            runOnMainSync(()->{
                web.setFindListener((index,count,done)->{if(done)found.set(count);});
                web.findAllAsync(needle);
            });
            until(()->found.get()>=0);
            if((found.get()>0)!=("你好".equals(needle)||"example".equals(needle)))
                throw new AssertionError("document text "+needle+" "+found.get());
        }
        runOnMainSync(()->{web.clearMatches();web.setFindListener(null);});
        stage("check link "+file);
        boolean markdown=file.endsWith(".md");
        // WebView does not consistently expose link nodes to instrumentation.
        // Tap the first visible link using its rendered underline.
        android.graphics.Rect bounds=new android.graphics.Rect();
        runOnMainSync(()->web.getGlobalVisibleRect(bounds));
        int[] origin=new int[2];
        runOnMainSync(()->web.getLocationOnScreen(origin));
        bounds.offsetTo(origin[0],origin[1]);
        int tapX=-1,tapY=-1;
        android.graphics.Bitmap frame=getUiAutomation().takeScreenshot();
        for(int y=bounds.top;y<bounds.bottom&&tapX<0;y++){
            int run=0;
            for(int x=bounds.left;x<bounds.right;x++){
                run=near(frame.getPixel(x,y),0x2264b5)?run+1:0;
                if(run>=activity.dp(18)){tapX=x;tapY=y-activity.dp(5);break;}
            }
        }
        frame.recycle();
        if(tapX<0)throw new AssertionError("missing link "+file);
        long start=android.os.SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),action,tapX,tapY,0);
            e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try{sendPointerSync(e);}finally{e.recycle();}
            Thread.sleep(60);
        }
        until(()->views().stream().anyMatch(v->v.hasWindowFocus()&&v instanceof TextView t
                &&t.getText().toString().endsWith(markdown?"/docs/guide.txt":"https://example.org/")));
        until(()->views().stream().anyMatch(v->v.hasWindowFocus()&&v.getId()==android.R.id.button2&&v.performClick()));
        until(web::hasWindowFocus);
        stage("inline image "+file);
        until(()->click(activity.getString(R.string.load_images)));
        until(()->views().stream().noneMatch(v->v instanceof Button&&v.getId()==android.R.id.button1)
                &&web.getProgress()==100&&web.getContentHeight()>0);
        // Verify pixels, not just successful parsing or the absence of a loading indicator.
        for(int i=0;i<20;i++){
            Thread.sleep(150);
            android.graphics.Bitmap screen=getUiAutomation().takeScreenshot();
            int hits=0;
            for(int y=0;y<screen.getHeight();y+=6)for(int x=0;x<screen.getWidth();x+=6)
                if(near(screen.getPixel(x,y),0x138a83))hits++;
            screen.recycle();
            if(hits>50)return;
            if(i==8)runOnMainSync(()->web.pageDown(true));
        }
        throw new AssertionError("missing inline image "+file);
    }
    private void previews() throws Exception {
        if(!"yes".equals(params.getString("sftp")))return;
        stage("open SFTP from title after cd");
        runOnMainSync(()->activity.pane.type("ws-docs\r"));
        until(()->contains("workspace inside"));
        until(()->previewControl(R.string.remote_files));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&v.hasWindowFocus()
                &&t.getText().toString().startsWith("guide.txt"))&&cancelDialog());
        until(activity::hasWindowFocus);
        runOnMainSync(()->activity.pane.type("ws-home\r"));
        until(()->contains("workspace outside"));
        stage("reopen SFTP after leaving docs");
        until(()->previewControl(R.string.remote_files));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&v.hasWindowFocus()
                &&activity.getString(R.string.file_actions).contentEquals(t.getText()))&&cancelDialog());
        until(activity::hasWindowFocus);
        for(String file:new String[]{"plot.png","report.md","index.html","sample.pdf","silent.wav","ball.webm"}){
            stage("SFTP preview "+file);
            runOnMainSync(()->activity.files(activity.current,null,null,file));
            until(()->item(activity.getString(R.string.preview)));
            until(()->{
                for(View v:views()){
                    if(!v.hasWindowFocus())continue;
                    if(v instanceof PreviewImage && file.endsWith(".png"))return true;
                    if(v instanceof android.webkit.WebView&&(file.endsWith(".md")||file.endsWith(".html")))return true;
                    if(v instanceof TextView text){
                        String shown=text.getText().toString();
                        if(shown.startsWith(activity.getString(R.string.preview_failed)))
                            throw new AssertionError("failed to preview "+file);
                        if(file.endsWith(".pdf")&&shown.equals("1 / 2"))return previewControl(R.string.page_next);
                        if("▶".equals(shown)&&v.isEnabled())return v.performClick();
                    }
                }
                return false;
            });
            if(file.endsWith(".md")||file.endsWith(".html"))checkDocument(file);
            if("yes".equals(params.getString("capture")))captureMirror("file-"+file);
            if(file.endsWith(".pdf")){
                until(()->views().stream().anyMatch(v->v instanceof TextView t&&"2 / 2".contentEquals(t.getText())));
                until(()->previewControl(R.string.page_previous));
                until(()->views().stream().anyMatch(v->v instanceof TextView t&&"1 / 2".contentEquals(t.getText())));
            }
            if(file.endsWith(".webm")||file.endsWith(".wav")){
                until(()->views().stream().anyMatch(v->v instanceof SeekBar bar&&bar.getProgress()>0&&bar.getMax()>=3000));
                until(()->click("Ⅱ"));
                until(()->views().stream().anyMatch(v->v instanceof Button b&&"▶".contentEquals(b.getText())));
            }
            until(()->views().stream().anyMatch(v->v.hasWindowFocus()&&v.getId()==android.R.id.button2&&v.performClick()));
            waitForIdleSync();
            until(this::cancelDialog);
            until(activity::hasWindowFocus);
        }
    }
    private void features() throws Exception {
        stage("compact session actions");
        until(()->click("•••"));
        until(()->{
            for(View v:views())if(v instanceof ListView list&&list.getCount()==6
                    &&activity.getString(R.string.find_terminal).equals(list.getItemAtPosition(0))){
                for(int i=0;i<list.getCount();i++)if(activity.getString(R.string.shutdown_remove).equals(list.getItemAtPosition(i)))
                    throw new AssertionError("shutdown beside disconnect");
                return item(activity.getString(R.string.rename_session));
            }
            return false;
        });
        until(this::cancelDialog);
        stage("rename");
        String original=activity.current.remote;
        until(()->click(activity.current.label()));
        String alias="Terminal "+params.getString("port");
        until(()->{
            for(View v:views())if(v instanceof EditText field){
                field.setText(alias);return accept();
            }
            return false;
        });
        until(()->alias.equals(activity.current.label()));
        stage("host info");
        if(!original.equals(activity.current.remote))throw new AssertionError("remote identity changed");
        until(()->click("•••"));until(()->item(activity.getString(R.string.session_manage)));
        until(()->item(activity.getString(R.string.host_info)));
        until(()->{
            for(View v:views())if(v instanceof TextView tv&&tv.getText().toString().contains("Linux"))return cancelDialog();
            return false;
        });
        stage("conversation scrolling menu");
        until(()->click("•••"));until(()->item(activity.getString(R.string.settings)));
        until(()->{
            for(View v:views())if(v instanceof ListView list&&list.hasWindowFocus()){
                for(int i=0;i<list.getCount();i++)
                    if(activity.getString(R.string.arrange_keys).equals(list.getItemAtPosition(i)))
                        throw new AssertionError("per-session key order");
            }
            return item(activity.getString(R.string.scroll_title));
        });
        until(()->item(activity.getString(R.string.scroll_remote)));
        until(()->activity.pane.scrollMode()==TerminalPane.ScrollMode.PAGES);
        until(()->click("•••"));until(()->item(activity.getString(R.string.settings)));
        until(()->item(activity.getString(R.string.scroll_title)));
        until(()->item(activity.getString(R.string.scroll_auto)));
        until(()->activity.pane.scrollMode()==TerminalPane.ScrollMode.AUTO);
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
            until(()->firstControl(activity.getString(R.string.send_here)));
            until(()->click(activity.getString(R.string.send_here)));
            stage("confirm upload");
            runOnMainSync(()->activity.pane.type("retry-upload\r"));
            until(()->contains("transfer fault armed"));
            until(()->{
                for(View v:views())if(v instanceof EditText f){
                    f.setText("sample image.png");return accept();
                }
                return false;
            });
            stage("retry failed SFTP transfer");
            until(()->click(activity.getString(R.string.transfer_retry)));
            stage("paste path");
            until(()->click(activity.getString(R.string.paste_path)));
            until(()->contains("sample image.png'"));
            runOnMainSync(()->activity.pane.type("\025"));
        }finally{cr.delete(uri,null,null);}
    }
    private void appearance()throws Exception{
        stage("appearance · themes and language without restarting SSH");
        for(Palette theme:new Palette[]{Palette.PAPER,Palette.IRIS,Palette.CLASSIC}){
            until(()->click("⚙"));
            until(()->item(activity.getString(R.string.app_theme)));
            until(()->{
                for(View v:views())if(v instanceof ListView list){
                    int i=theme.ordinal();
                    if(list.getCount()==3&&list.getItemAtPosition(i).toString().endsWith(activity.getString(theme.label)))
                        return list.performItemClick(list.getChildAt(i),i,list.getItemIdAtPosition(i));
                }
                return false;
            });
            until(()->activity.hasWindowFocus()&&NativeActivity.palette==theme&&Appearance.palette(activity)==theme);
            if("yes".equals(params.getString("capture")))captureMirror("theme-"+theme.name());
        }
        for(String[] choice:new String[][]{{"English","Settings"},{"繁體中文","設定"},
                {"日本語","設定"},{"Español","Ajustes"},{"Français","Réglages"},{"Deutsch","Einstellungen"},
                {"Português","Configurações"},{"Русский","Настройки"},{"简体中文","设置"}}){
            until(()->click("⚙"));
            until(()->item(activity.getString(R.string.app_language)));
            until(()->item(choice[0]));
            until(()->activity.hasWindowFocus()&&activity.getString(R.string.settings).equals(choice[1])
                    &&views().stream().anyMatch(v->v instanceof Button b&&choice[1].contentEquals(
                            b.getContentDescription()==null?"":b.getContentDescription())));
            if(activity.isDestroyed())throw new AssertionError("locale recreated SSH activity");
        }
        until(()->click("⚙"));
        until(()->item(activity.getString(R.string.app_language)));
        until(()->item(activity.getString(R.string.screen_system)));
        until(()->activity.hasWindowFocus()&&Appearance.selected(activity).isEmpty());
    }
    private void testLocales(){
        String[][] cases={
            {"en-US","Settings"},{"zh-CN","设置"},{"zh-SG","设置"},{"zh-TW","設定"},
            {"zh-HK","設定"},{"zh-Hant","設定"},{"ja-JP","設定"},{"ko-KR","Settings"},
            {"es-MX","Ajustes"},{"fr-CA","Réglages"},{"de-AT","Einstellungen"},
            {"pt-BR","Configurações"},{"pt-PT","Configurações"},{"ru-RU","Настройки"},
            {"it-IT,ko-KR,zh-TW","設定"},{"ar-SA","Settings"},{"it-IT","Settings"},{"en-US,ja-JP","Settings"}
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
    private boolean recorded(NativeActivity.Tab tab){
        return activity.find(tab.id)==tab;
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
        until(()->menuFor(tab));if(online)until(()->item(activity.getString(R.string.session_manage)));until(()->item(end));until(this::cancelDialog);
        if(!recorded(tab))throw new AssertionError("removed on cancel");
        if(online){
            stage("failed shutdown retains live session");
            until(()->menuFor(tab));if(online)until(()->item(activity.getString(R.string.session_manage)));until(()->item(end));until(this::accept);
            until(()->tab.ending==null&&"online".equals(tab.state)&&recorded(tab));
        }
        stage(online?"end online":"end detached");
        until(()->menuFor(tab));if(online)until(()->item(activity.getString(R.string.session_manage)));until(()->item(end));until(this::accept);
        if(!online)password();
        until(()->activity.current==null&&!recorded(tab));
    }
    private void keyLogin(String profile) throws Exception {
        for(int attempt=0;attempt<4;attempt++){
            stage("device key "+attempt);
            until(()->click("•••"));
            until(()->item(activity.getString(R.string.session_manage)));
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
    private OtpActivity openOtp() throws Exception {
        ActivityMonitor monitor=addMonitor(OtpActivity.class.getName(),null,false);
        until(()->click(activity.getString(R.string.otp_title)));
        OtpActivity page=(OtpActivity)waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        if(page==null)throw new AssertionError("OTP page");
        until(()->page.hasWindowFocus());
        runOnMainSync(()->{
            if((page.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)==0)
                throw new AssertionError("unprotected codes");
        });
        return page;
    }
    private boolean otpText(String value){
        return views().stream().anyMatch(v->v instanceof TextView t&&value.contentEquals(t.getText()));
    }
    private boolean fillOtp(int hint,String value){
        for(View v:views())if(v instanceof EditText f&&f.getHint()!=null&&activity.getString(hint).contentEquals(f.getHint())){
            f.setText(value);return true;
        }
        return false;
    }
    private void otpBackup(OtpActivity page) throws Exception {
        stage("OTP mobile backup");
        var resolver=page.getContentResolver();
        var values=new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"test-otp-"+UUID.randomUUID()+".otp");
        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
        var uri=resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new AssertionError("test file");
        ActivityMonitor picker=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent intent){
                if(!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())&&!Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction()))return null;
                return new ActivityResult(android.app.Activity.RESULT_OK,new Intent().setData(uri));
            }
        };
        addMonitor(picker);
        try{
            String pass="test passphrase 密码";
            until(()->click(page.getString(R.string.otp_export)));
            until(()->item(page.getString(R.string.otp_encrypted)));
            until(()->fillOtp(R.string.password_label,pass)&&fillOtp(R.string.otp_repeat,pass)&&accept());
            until(()->{
                try(var in=resolver.openInputStream(uri)){return OtpFiles.encrypted(OtpFiles.read(in));}
                catch(Exception e){return false;}
            });
            stage("OTP restore counter");
            until(()->click("•••"));
            until(()->item(page.getString(R.string.delete)));
            until(this::accept);
            until(()->otpText(page.getString(R.string.otp_empty))&&click(page.getString(R.string.otp_import)));
            until(()->fillOtp(R.string.password_label,pass)&&accept());
            until(()->otpText(page.getString(R.string.otp_preview,1,0))&&accept());
            until(()->otpText("287082"));
        }finally{
            removeMonitor(picker);
            resolver.delete(uri,null,null);
        }
    }
    // Render actual app screens with fictional data on a dedicated preview AVD.
    private org.json.JSONObject galleryHost(int i) throws Exception {
        String[] names={"Studio","Home Lab","Build Server"};
        return new org.json.JSONObject().put("id","demo"+i).put("name",names[i])
                .put("host",new String[]{"studio.example.org","lab.example.org","ci.example.org"}[i])
                .put("user","lin").put("port",22).put("mode",i==1?"tmux":"robotou");
    }
    private void gallery() throws Exception {
        if(!BuildConfig.DEBUG||!getTargetContext().getPackageName().endsWith(".preview"))
            throw new AssertionError("dedicated preview AVD only");
        var store=getTargetContext().getSharedPreferences("library",0);
        var hosts=new org.json.JSONArray();
        for(int i=0;i<3;i++)hosts.put(galleryHost(i));
        var records=new org.json.JSONArray();
        for(int i=0;i<2;i++)records.put(new org.json.JSONObject().put("host","demo"+i)
                .put("id",Integer.toString(i+1).repeat(32)).put("alias",i==0?"API · Studio":"Logs · Home Lab")
                .put("mode",i==0?"robotou":"tmux"));
        String data=store.getString("data",null);
        String demo=new org.json.JSONObject().put("hosts",hosts).put("records",records).toString();
        if(demo.equals(data))data=null; // Recover an interrupted gallery run.
        if(data!=null&&!new org.json.JSONObject(data).optString("hosts","[]").equals("[]"))
            throw new AssertionError("empty preview profile required");
        store.edit().putString("data",demo).commit();
        try{
            launch();
            until(()->activity.hasWindowFocus()&&buttonShown(R.string.toolbox));
            stage("hosts");captureMirror("hosts");
            until(()->click("⚙"));until(()->item(activity.getString(R.string.terminal_font)));
            stage("terminal font");captureMirror("terminal-font");
            until(this::cancelDialog);
            until(activity::hasWindowFocus);
            until(()->click("⚙"));until(()->item(activity.getString(R.string.arrange_keys)));
            stage("shortcuts");captureMirror("shortcuts");
            until(this::cancelDialog);
            until(()->activity.hasWindowFocus()&&click("⚙"));
            until(()->item(activity.getString(R.string.app_theme)));
            stage("themes");captureMirror("themes");
            until(this::cancelDialog);
            until(activity::hasWindowFocus);
            stage("gamepad");
            ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
            until(()->click(activity.getString(R.string.bt_game)));
            var game=waitForMonitorWithTimeout(monitor,8000);removeMonitor(monitor);
            until(()->game.hasWindowFocus()&&game.getResources().getConfiguration().orientation==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE);
            captureMirror("gamepad");
            runOnMainSync(game::finish);
            until(activity::hasWindowFocus);
            stage("quick keys");
            monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
            until(()->click(activity.getString(R.string.tool_bt)));
            var keys=waitForMonitorWithTimeout(monitor,8000);removeMonitor(monitor);
            until(()->keys.hasWindowFocus()&&keys.getResources().getConfiguration().orientation==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE&&click("⚡"));
            Thread.sleep(600);captureMirror("quick-keys");
            until(this::cancelDialog);
            runOnMainSync(keys::finish);
            until(activity::hasWindowFocus);
            stage("wifi");
            monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
            until(()->click(activity.getString(R.string.net_keys)));
            var net=waitForMonitorWithTimeout(monitor,8000);removeMonitor(monitor);
            until(()->views().stream().filter(v->v instanceof EditText&&v.getContext()!=activity).count()==2);
            until(()->net.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE);
            Thread.sleep(1000);
            captureMirror("wifi");
            runOnMainSync(net::finish);
            until(()->activity.hasWindowFocus()&&activity.getResources().getConfiguration().orientation==
                    android.content.res.Configuration.ORIENTATION_PORTRAIT);
            stage("terminal");
            NativeActivity.Tab tab=new NativeActivity.Tab(galleryHost(0),"3".repeat(32),"robotou");
            tab.alias="API · Studio";tab.state="online";tab.started=true;
            runOnMainSync(()->activity.open(tab));
            until(()->activity.pane.getWidth()>0);
            runOnMainSync(()->{
                String prompt="\033[1;32mlin@studio\033[0m:\033[36m~/api\033[0m $ ";
                String text=prompt+"git status -sb\r\n## main...origin/main\r\n\r\n"+
                    prompt+"./test.sh\r\n\033[32mPASS\033[0m  api / status      12 ms\r\n"+
                    "\033[32mPASS\033[0m  api / projects    21 ms\r\n\033[32mPASS\033[0m  api / search      18 ms\r\n"+
                    "\r\n\033[1m3 tests passed\033[0m\r\n\r\n"+prompt+"pwd\r\n/home/lin/api\r\n\r\n"+
                    prompt+"ls docs\r\n\033[36mimages\033[0m   guide.md   api.md\r\n\r\n"+
                    prompt+"./report.sh\r\n\033[1;36mCoverage report\033[0m\r\n"+
                    "Lines      96.2%   1241 / 1290\r\nBranches   93.8%    244 / 260\r\n\r\n"+
                    "Report   /home/lin/api/report.md\r\nGraph    /home/lin/api/coverage.png\r\n"+
                    "Docs     https://example.org/api\r\n\r\n"+prompt;
                tab.buffer.append(text.getBytes(StandardCharsets.UTF_8));
                activity.pane.invalidate();
            });
            captureMirror("terminal");
            long start=android.os.SystemClock.uptimeMillis();
            runOnMainSync(()->selectionTouch(start,MotionEvent.ACTION_DOWN,6,11));
            Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+350);
            runOnMainSync(()->selectionTouch(start,MotionEvent.ACTION_UP,6,11));
            Thread.sleep(400);
            captureMirror("selection");
            runOnMainSync(()->activity.pane.clearSelection());
            until(()->click("•••"));captureMirror("session-menu");
            until(()->item(activity.getString(R.string.find_terminal)));
            findQuery("PASS",4);matchStep(R.string.find_prev,3,4);
            captureMirror("find");
        }finally{store.edit().putString("data",data).commit();}
    }
    private void examples() throws Exception {
        if(!BuildConfig.DEBUG||!getTargetContext().getPackageName().endsWith(".preview"))
            throw new AssertionError("examples require a dedicated preview AVD");
        stage("Bluetooth keyboard");
        ActivityMonitor monitor=addMonitor(BluetoothInputActivity.class.getName(),null,false);
        until(()->click(activity.getString(R.string.tool_bt)));
        BluetoothInputActivity input=(BluetoothInputActivity)waitForMonitorWithTimeout(monitor,6000);
        removeMonitor(monitor);
        until(()->input.hasWindowFocus()&&click(input.getString(R.string.bt_enable)));
        until(this::accept);
        until(()->input.hasWindowFocus()&&buttonShown(R.string.bt_devices));
        captureMirror("bluetooth");
        until(()->click(input.getString(R.string.bt_devices)));
        until(()->item(input.getString(R.string.bt_find)));
        until(()->otpText(input.getString(R.string.bt_search))||otpText(input.getString(R.string.bt_no_results)));
        until(this::cancelDialog);
        runOnMainSync(input::finish);
        until(activity::hasWindowFocus);
        stage("offline sample accounts");
        OtpStore vault=new OtpStore(getTargetContext());
        if(!vault.load().isEmpty())throw new AssertionError("use an empty emulator");
        List<OtpEntry> samples=new ArrayList<>();
        String[] names={"Google:lin@demo.io","GitHub:lin-dev","Microsoft:studio","GitLab:robotou","Studio:design"};
        String[] notes={"日常登录","代码仓库","团队邮箱","项目协作","设计平台"};
        String[] tags={"个人","开发","工作","开发","工作"};
        for(int i=0;i<names.length;i++){
            String key=org.bouncycastle.util.encoders.Base32.toBase32String(("example-only-key"+i).getBytes(StandardCharsets.UTF_8));
            samples.add(new OtpDetails(null).apply(OtpEntry.manual(names[i],key),notes[i],tags[i],i==0,""));
        }
        vault.save(samples);
        try{
            OtpActivity page=openOtp();
            until(()->otpText("GitHub · lin-dev"));
            Thread.sleep(1100);
            // Render the fixture view only. The production window remains FLAG_SECURE.
            runOnMainSync(()->{
                View root=page.findViewById(android.R.id.content);
                for(View v:views())if(v instanceof ListView list&&list.getCount()==samples.size()){
                    for(int i=0;i<samples.size();i++){
                        if(!((OtpEntry)list.getItemAtPosition(i)).uri().equals(samples.get(i).uri()))throw new AssertionError("unexpected data");
                    }
                    var bitmap=android.graphics.Bitmap.createBitmap(root.getWidth(),root.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                    var canvas=new android.graphics.Canvas(bitmap);
                    canvas.drawColor(NativeActivity.palette.bg);
                    root.draw(canvas);
                    try(var out=activity.openFileOutput("otp.png",0)){
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                    }catch(java.io.IOException e){throw new AssertionError(e);}
                    return;
                }
                throw new AssertionError("sample list");
            });
            runOnMainSync(page::finish);
        }finally{vault.save(Collections.emptyList());}
    }
    private void otpPage() throws Exception {
        stage("OTP custom logo backup");
        String icon;
        try(var stream=getTargetContext().getResources().openRawResource(R.drawable.otp_google)){
            icon=OtpLogo.thumbnail(PreviewContent.read(stream,512*1024,false));
        }
        if(params.containsKey("onlineLogo")){
            stage("OTP HTTPS logo");
            icon=OtpLogo.download("https://www.google.com/images/branding/googleg/1x/googleg_standard_color_128dp.png");
        }
        OtpEntry fixture=OtpEntry.manual("Test:logo","JBSWY3DPEHPK3PXP");
        OtpEntry custom=new OtpDetails(null).apply(fixture,"Test note","tag",true,icon);
        char[] pass="fixture only".toCharArray();
        byte[] backup=OtpFiles.backup(Collections.singletonList(custom),pass);
        OtpEntry restored=OtpFiles.restore(backup,pass).get(0);
        OtpDetails details=new OtpDetails(restored);
        if(!details.pinned||!details.tags.equals("tag")||!details.note.equals("Test note")
                ||!OtpLogo.custom(details.logo)||!details.logo.equals(icon)||!restored.setupUri().equals(fixture.uri()))
            throw new AssertionError("custom display metadata");
        stage("OTP empty test device");
        OtpActivity page=openOtp();
        until(()->otpText(page.getString(R.string.otp_empty)));
        if(page.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED
                &&PairDialog.canScan(page)){
            stage("OTP camera");
            until(()->click(page.getString(R.string.otp_add)));
            until(()->item(page.getString(R.string.net_scan)));
            until(()->views().stream().anyMatch(v->v instanceof android.view.SurfaceView preview
                    &&preview.getHolder().getSurface().isValid()));
            until(this::cancelDialog);
        }
        stage("OTP manual key");
        until(()->click(page.getString(R.string.otp_add)));
        until(()->item(page.getString(R.string.otp_manual)));
        until(()->fillOtp(R.string.otp_name,"Example:alice")&&fillOtp(R.string.otp_secret,"JBSWY3DPEHPK3PXP")&&accept());
        until(()->otpText("Example · alice"));
        stage("OTP details");
        until(()->click("•••"));
        until(()->item(page.getString(R.string.otp_edit)));
        stage("OTP edit form");
        until(()->{
            if(!fillOtp(R.string.otp_note,"fixture note")||!fillOtp(R.string.otp_tags,"work, Work，test"))return false;
            for(View v:views())if(v instanceof CheckBox pin&&page.getString(R.string.otp_pin).contentEquals(pin.getText())){
                pin.setChecked(true);
                return accept();
            }
            return false;
        });
        stage("OTP saved note, tags and pin");
        until(()->otpText("★  Example · alice")&&otpText("work, test  ·  fixture note"));
        stage("OTP QR export");
        until(()->click("•••"));
        until(()->item(page.getString(R.string.otp_qr)));
        until(this::accept);
        until(()->{
            for(View v:views())if(v instanceof ImageView image&&image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable d
                    &&d.getBitmap().getWidth()==640){
                android.graphics.Bitmap bitmap=d.getBitmap();
                int[] pixels=new int[640*640];
                bitmap.getPixels(pixels,0,640,0,0,640,640);
                byte[] frame=new byte[pixels.length];
                for(int i=0;i<pixels.length;i++)frame[i]=(byte)pixels[i];
                try{
                    String uri=QrCamera.decode(frame,640,640);
                    if(uri.contains("codeDisplay"))throw new AssertionError("private fields in QR");
                    if(!OtpEntry.parse(uri).sameKey(OtpEntry.manual("user","JBSWY3DPEHPK3PXP")))throw new AssertionError();
                    return accept();
                }catch(com.google.zxing.ReaderException e){throw new AssertionError();}
            }
            return false;
        });
        stage("OTP encrypted reopen");
        runOnMainSync(page::finish);
        until(()->activity.hasWindowFocus());
        byte[] bytes=java.nio.file.Files.readAllBytes(new java.io.File(getTargetContext().getNoBackupFilesDir(),"otp.v1").toPath());
        if(new String(bytes,StandardCharsets.UTF_8).contains("JBSWY3DP"))throw new AssertionError();
        OtpActivity reopened=openOtp();
        until(()->otpText("★  Example · alice")&&otpText("work, test  ·  fixture note"));
        until(()->fillOtp(R.string.otp_search,"fixture")&&otpText("★  Example · alice"));
        until(()->click("•••"));
        until(()->item(page.getString(R.string.delete)));
        until(this::accept);
        until(()->otpText(page.getString(R.string.otp_empty)));
        stage("OTP import, preview and advance");
        until(()->click(page.getString(R.string.otp_add)));
        until(()->item(page.getString(R.string.otp_paste)));
        until(()->fillOtp(R.string.otp_uri,"otpauth://hotp/test?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&counter=0")&&accept());
        until(()->otpText(page.getString(R.string.otp_preview,1,0))&&accept());
        until(()->otpText("755224")&&click("•••"));
        until(()->item(page.getString(R.string.otp_next)));
        until(this::accept);
        until(()->otpText("287082"));
        otpBackup(reopened);
        until(()->otpText("287082")&&click("•••"));
        until(()->item(page.getString(R.string.delete)));
        until(this::accept);
        until(()->otpText(page.getString(R.string.otp_empty)));
        runOnMainSync(reopened::finish);
    }
    private static int fixturePixel(int x,int y){
        int seed=(y*3840+x)*0x45d9f3b;
        return 0xff000000|((seed^(seed>>>16))*0x45d9f3b);
    }
    private static void pixels(RemoteImage.Frame frame,int left,int top){
        android.graphics.Bitmap b=frame.bitmap();
        if(b.getWidth()!=960||b.getHeight()!=540)throw new AssertionError("dimensions");
        int[] row=new int[960];
        for(int y=0;y<540;y++){
            b.getPixels(row,0,960,0,y,960,1);
            for(int x=0;x<960;x++){
                if(row[x]!=fixturePixel(x+left,y+top))throw new AssertionError("pixel");
            }
        }
    }
    private void scaledPan(RemoteImage remote,int zoom)throws Exception{
        ImageTiles.View first=new ImageTiles.View(960,540,zoom,1100,740);
        ImageTiles.View shifted=new ImageTiles.View(960,540,zoom,1484,740);
        RemoteImage.Frame base=remote.read(first,null);
        RemoteImage.Frame pan=remote.read(shifted,base);
        RemoteImage.Frame full=remote.read(shifted,null);
        if(!pan.bitmap().sameAs(full.bitmap()))throw new AssertionError("scaled pixels");
        if(pan.reused()&&pan.bytes()>=full.bytes())throw new AssertionError("scaled bytes");
        stage("image loop scale "+zoom+" reused "+pan.reused()+" bytes "+pan.bytes()+"/"+full.bytes());
        // Pan back from an odd-sized edge, checking both pixels and drawing origin.
        ImageTiles.View edge=new ImageTiles.View(381,215,zoom,3840,2160);
        RemoteImage.Frame corner=remote.read(edge,null);
        ImageTiles.View inset=new ImageTiles.View(385,217,zoom,3840-193000/zoom-19,2160-109000/zoom-17);
        RemoteImage.Frame delta=remote.read(inset,corner);
        RemoteImage.Frame check=remote.read(inset,null);
        if(!delta.bitmap().sameAs(check.bitmap())||!delta.bounds().equals(check.bounds()))
            throw new AssertionError("scaled edge");
        if(delta.reused()&&(delta.grid()==null||Math.abs(delta.bounds().left*zoom/1000-delta.grid().x())>.001f))
            throw new AssertionError("sampling grid");
    }
    // Check the composited View instead of only the network decoder. A newly
    // uncovered strip must eventually contain original rather than sampled pixels.
    private static boolean drawnPatch(PreviewImage image,int offset){
        int w=image.getWidth(),h=image.getHeight();
        int x=offset==0?w/2-16:w-40,y=h/2-16;
        android.graphics.Bitmap sample=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888);
        try{
            android.graphics.Canvas canvas=new android.graphics.Canvas(sample);
            canvas.translate(-x,-y);
            image.draw(canvas);
            // The center can lie between two pixel centers for an odd dialog size.
            int left=(3840-w)/2+x+offset,top=(2160-h)/2+y;
            for(int sx=left-1;sx<=left+1;sx++)for(int sy=top-1;sy<=top+1;sy++){
                if(sample.getPixel(0,0)!=fixturePixel(sx,sy))continue;
                for(int j=0;j<32;j++)for(int i=0;i<32;i++)
                    if(sample.getPixel(i,j)!=fixturePixel(sx+i,sy+j))return false;
                return true;
            }
            return false;
        }finally{sample.recycle();}
    }
    private static void dragImage(PreviewImage image,int dx){
        long start=android.os.SystemClock.uptimeMillis();
        for(int i=0;i<=101;i++){
            int action=i==0?MotionEvent.ACTION_DOWN:i==101?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE;
            float x=image.getWidth()/2f+dx*(.5f-Math.min(i,100)/100f);
            MotionEvent e=MotionEvent.obtain(start,start+i,action,x,image.getHeight()/2f,0);
            image.dispatchTouchEvent(e);e.recycle();
        }
    }
    private void imageLoop()throws Exception{
        String name="~/4k sample.png";
        com.jcraft.jsch.Session session=activity.connection(activity.current.id).onlineSession();
        String home;
        try(RemoteFiles files=new RemoteFiles(session)){
            files.connect();home=files.home();
            try{files.preview(name);throw new AssertionError("unbounded read");}
            catch(PreviewContent.TooLarge expected){}
        }
        stage("image loop legacy");
        try(RemoteImage legacy=new RemoteImage(session,home,home+"/4k sample.png")){
            legacy.read(ImageTiles.View.fit(960,540),null);
            throw new AssertionError("legacy accepted");
        }catch(PreviewContent.TooLarge expected){}
        stage("image loop interrupted stream");
        try(RemoteImage cut=new RemoteImage(session,home,home+"/4k sample.png")){
            cut.read(ImageTiles.View.fit(960,540),null);
            throw new AssertionError("cut accepted");
        }catch(java.io.IOException|com.jcraft.jsch.JSchException expected){}
        stage("image loop overview");
        try(RemoteImage remote=new RemoteImage(session,home,home+"/4k sample.png")){
            long start=android.os.SystemClock.elapsedRealtime();
            RemoteImage.Frame fit=remote.read(ImageTiles.View.fit(960,540),null);
            long elapsed=android.os.SystemClock.elapsedRealtime()-start;
            if(fit.shape().crop().width()!=3840||fit.shape().crop().height()!=2160)throw new AssertionError();
            stage("image loop fit "+elapsed+"ms "+fit.bytes()+" bytes");
            RemoteImage.Frame initial=remote.read(new ImageTiles.View(960,540,1000,480,270),null);
            pixels(initial,0,0);
            stage("image loop pan from "+initial.bytes());
            RemoteImage.Frame pan=remote.read(new ImageTiles.View(960,540,1000,672,270),initial);
            if(!pan.reused()||pan.bytes()>=initial.bytes()/2)throw new AssertionError("pan");
            pixels(pan,192,0);
            RemoteImage.Frame diagonal=remote.read(new ImageTiles.View(960,540,1000,600,400),pan);
            pixels(diagonal,120,130);
            String peak=java.nio.file.Files.readAllLines(java.nio.file.Paths.get("/proc/self/status")).stream()
                    .filter(line->line.startsWith("VmHWM:")).findFirst().orElse("");
            stage("image loop pan "+pan.bytes()+" diagonal "+diagonal.bytes()+" "+peak);
            scaledPan(remote,500);
            scaledPan(remote,333);
            com.jcraft.jsch.ChannelSftp change=(com.jcraft.jsch.ChannelSftp)session.openChannel("sftp");
            try{
                change.connect(8000);change.setMtime(home+"/4k sample.png",123456);
            }finally{change.disconnect();}
            try{remote.read(initial.view(),diagonal);throw new AssertionError("accepted stale image");}
            catch(RemoteImage.Changed expected){}
        }
        stage("image loop dialog");
        runOnMainSync(()->activity.showPreview(activity.current,name));
        PreviewImage[] dialog=new PreviewImage[1];
        until(()->{
            for(View v:views())if(v instanceof PreviewImage image&&image.getWidth()>=128&&image.getHeight()>=64){
                // Keep the test at 1:1 even on very high resolution tablets where
                // the preview deliberately limits a single bitmap to 4M pixels.
                if(image.getWidth()>1920||image.getHeight()>1600){
                    ViewGroup.LayoutParams lp=image.getLayoutParams();
                    lp.width=Math.min(1920,image.getWidth());lp.height=Math.min(1600,image.getHeight());
                    image.setLayoutParams(lp);return false;
                }
                dialog[0]=image;
                return image.performClick();
            }
            return false;
        });
        PreviewImage image=dialog[0];
        stage("image loop rendered center");
        until(()->drawnPatch(image,0));
        int dx=Math.min(image.getWidth()/2,240);
        stage("image loop rendered strip");
        runOnMainSync(()->dragImage(image,dx));
        until(()->drawnPatch(image,dx));
        stage("image loop rendered pixels 2048/2048 drag "+dx);
        runOnMainSync(()->dragImage(image,-dx));
        Thread.sleep(160);
        runOnMainSync(()->activity.showPreview(activity.current,"~/other.txt"));
        until(()->views().stream().anyMatch(v->v instanceof TextView t&&"switched document".contentEquals(t.getText())));
        Thread.sleep(500);
        runOnMainSync(()->{
            if(views().stream().anyMatch(v->v instanceof PreviewImage))throw new AssertionError("stale image");
        });
        until(this::cancelDialog);
        until(activity::hasWindowFocus);
        String peak=java.nio.file.Files.readAllLines(java.nio.file.Paths.get("/proc/self/status")).stream()
                .filter(line->line.startsWith("VmHWM:")).findFirst().orElse("");
        stage("image loop done "+peak);
    }
    // Explicit emulator-only test. Register through the system responder and browse
    // through the same UI as a user. Never open an SSH connection to the advertisement.
    private void testLan() throws Exception {
        if(!"ranchu".equals(android.os.Build.HARDWARE)&&!"goldfish".equals(android.os.Build.HARDWARE))
            throw new AssertionError("requires a test emulator");
        var original=activity.getSharedPreferences("library",0).getString("data","");
        stage("open and refresh LAN discovery");
        until(()->clickOn(activity,activity.getString(R.string.discover_hosts)));
        runOnMainSync(()->{
            var first=activity.discovery;
            first.dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        });
        waitForIdleSync();
        if(activity.discovery==null)throw new AssertionError("refresh");
        stage("register temporary SSH advertisement");
        var manager=activity.getSystemService(android.net.nsd.NsdManager.class);
        var service=new android.net.nsd.NsdServiceInfo();
        String id="robotou-test-"+UUID.randomUUID().toString().substring(0,8);
        service.setServiceName(id);service.setServiceType("_ssh._tcp.");service.setPort(32222);
        var ready=new java.util.concurrent.CompletableFuture<Boolean>();
        var registration=new android.net.nsd.NsdManager.RegistrationListener(){
            public void onServiceRegistered(android.net.nsd.NsdServiceInfo s){ready.complete(true);}
            public void onRegistrationFailed(android.net.nsd.NsdServiceInfo s,int error){ready.complete(false);}
            public void onServiceUnregistered(android.net.nsd.NsdServiceInfo s){}
            public void onUnregistrationFailed(android.net.nsd.NsdServiceInfo s,int error){}
        };
        manager.registerService(service,android.net.nsd.NsdManager.PROTOCOL_DNS_SD,registration);
        try{
            if(!ready.get(8,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("register");
            stage("select resolved service");
            long deadline=android.os.SystemClock.elapsedRealtime()+16000;
            String[] address={null};
            do{
                runOnMainSync(()->{
                    var dialog=activity.discovery.dialog;
                    var all=new ArrayList<View>();collect(dialog.getWindow().getDecorView(),all);
                    for(View view:all)if(view instanceof ListView list){
                        for(int i=0;i<list.getCount();i++){
                            var host=(LanDiscovery.Host)list.getItemAtPosition(i);
                            if(host.name().startsWith(id)&&host.port()==32222){
                                address[0]=host.ip();
                                list.performItemClick(null,i,list.getItemIdAtPosition(i));return;
                            }
                        }
                    }
                });
                if(address[0]!=null)break;
                Thread.sleep(200);
            }while(android.os.SystemClock.elapsedRealtime()<deadline);
            if(address[0]==null)throw new AssertionError("no result");
            waitForIdleSync();
            stage("verify manual confirmation without auto-login");
            runOnMainSync(()->{
                if(activity.current!=null||activity.discovery!=null)throw new AssertionError("unexpected connection");
                if(android.os.Build.VERSION.SDK_INT>=29){
                    var fields=new ArrayList<String>();
                    for(View v:views())if(v instanceof EditText t&&t.getRootView()!=activity.getWindow().getDecorView())
                        fields.add(t.getText().toString());
                    if(!fields.equals(Arrays.asList(address[0],"","32222","")))throw new AssertionError("prefill");
                }
                if(!original.equals(activity.getSharedPreferences("library",0).getString("data","")))
                    throw new AssertionError("unconfirmed host saved");
            });
        }finally{
            manager.unregisterService(registration);
            runOnMainSync(()->activity.finish());
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            getTargetContext().getSharedPreferences("library",0).edit().putBoolean("autoUpdate",false).apply();
            if("yes".equals(params.getString("editor"))){
                launch();testEditor();result.putString("editor","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("lan"))){
                launch();testLan();result.putString("lan","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("discovery"))){
                stage("session picker and persistence");
                launch();
                testSessionChoices();
                runOnMainSync(()->{
                    var h=new org.json.JSONObject();
                    var live=new NativeActivity.Tab(h,"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","robotou");
                    var tmux=new NativeActivity.Tab(h,"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","tmux");
                    live.started=tmux.started=true;
                    live.remote="remote-only";
                    String saved=NativeActivity.savedSessions(Arrays.asList(live,tmux)).toString();
                    if(saved.contains(live.id)||saved.contains(live.remote)||!saved.contains(tmux.id))
                        throw new AssertionError("unexpected persistence");
                    activity.finish();
                });
                result.putString("discovery","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("imageDetail"))){
                stage("decode original pixels");
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(2400,1200,android.graphics.Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(android.graphics.Color.BLUE);
                bitmap.setPixel(1200,600,android.graphics.Color.RED);
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out))throw new AssertionError();
                bitmap.recycle();
                PreviewImage.Source source=ContentPreview.decode(out.toByteArray());
                if(source.sample()!=2)throw new AssertionError("expected sampled overview");
                ImageViewport viewport=new ImageViewport(source.width(),source.height());
                viewport.resize(540,360);
                viewport.toggle(270,180);
                android.graphics.Bitmap detail=source.region(viewport.region());
                if(detail.getWidth()!=540||detail.getHeight()!=360
                        ||detail.getPixel(270,180)!=android.graphics.Color.RED
                        ||detail.getPixel(271,180)!=android.graphics.Color.BLUE)throw new AssertionError("wrong pixel");
                detail.recycle();
                result.putString("imageDetail","ok");finish(-1,result);return;
            }
            stage("launch");
            if("yes".equals(params.getString("gallery"))){
                gallery();result.putString("gallery","ok");finish(-1,result);return;
            }
            launch();
            if("yes".equals(params.getString("updateProgress"))){
                stage("update progress");
                UpdateChecks.verify(activity);
                UpdateChecks.progress(this,activity);
                result.putString("updateProgress","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("examples"))){
                examples();result.putString("examples","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("otp"))){
                otpPage();result.putString("otp","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("appearance"))){
                appearance();result.putString("appearance","ok");finish(-1,result);return;
            }
            if(NativeActivity.experiments(activity))toggleExperiments(false);
            if(params.containsKey("serialPin")||"yes".equals(params.getString("mirror")))toggleExperiments(true);
            if(params.containsKey("serialPin")){
                serialPage(params.getString("serialPin"));
                result.putString("serial","ok");finish(-1,result);return;
            }
            if(params.containsKey("networkPin")){
                networkPage(params.getString("networkPin"));
                result.putString("network","ok");finish(-1,result);return;
            }
            if("yes".equals(params.getString("screenTimer")))testScreenTimer();
            if(!params.containsKey("port")){
                setScreen(activity.getString(R.string.screen_always),true);
                testOrientation();testSessionChoices();
                toggleExperiments(true);
                if(BuildConfig.HAS_EXPERIMENTS){serialPage(null);toggleExperiments(false);}
                networkPage(null);usbPages();gamepadPage();testHandedness();}
            else if(HandedRow.enabled(activity))toggleLayout("⚙");
            stage("locales");testLocales();
            stage("updates");UpdateChecks.verify(activity);
            stage("keystore");
            testStore();
            stage("licenses");
            until(()->click("⚙"));
            String licenses=activity.getString(R.string.licenses);
            until(()->item(licenses));
            until(()->item("NOTICE · robotou Mobile"));
            until(()->{
                for(View view:views())if(view instanceof TextView tv &&
                        tv.getText().toString().contains("Termux v0.118.3") &&
                        tv.getText().toString().contains("JSch 2.28.9"))return cancelDialog();
                return false;
            });
            stage("privacy");
            until(()->click("⚙"));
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
                until(()->item(activity.getString(R.string.privacy_policy)));
                if(!"https://raw.githubusercontent.com/12Tall/robotou_mobile/main/PRIVACY.txt".equals(destination[0]))
                    throw new AssertionError("privacy policy destination");
            }finally{removeMonitor(monitor);}
            stage("support");
            until(()->click("⚙"));
            until(()->item(activity.getString(R.string.support_title)));
            for(int method:new int[]{R.string.paypal,R.string.alipay}){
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
            if("yes".equals(params.getString("keyLogin")))globalTerminalSettings();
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
                String host=BuildConfig.APPLICATION_ID.endsWith(".imagecheck.preview")?"127.0.0.1":"10.0.2.2";
                fields.get(0).setText(host);fields.get(1).setText("android");fields.get(2).setText("65536");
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
            if(!fixture)directionPicker(false);
            stage("scrolling");runOnMainSync(this::scrollTest);
            if(!fixture)selectText();
            stage("terminal parser");
            TerminalPane.Buffer sample=new TerminalPane.Buffer(new TerminalPane.Listener(){
                public void write(byte[] data){}
                public void resize(int w,int h){}
                public void copy(){}
                public void paste(){}
                public void modifiersConsumed(){}
            });
            checkGlyphWidth(sample);
            byte[] bytes="\033[31mRED\033[0m 中文\r\n123\rOK".getBytes(StandardCharsets.UTF_8);
            for(byte b:bytes)sample.append(new byte[]{b});
            if(!sample.text().contains("RED 中文") || !sample.text().contains("OK3"))throw new AssertionError();
            if(fixture){
                stage("open");
                if(keyLogin)setScreen(activity.getString(R.string.screen_minutes,15),true);
                // Older test sessions can push the new host outside the ListView viewport.
                until(()->{
                    if(click(name))return true;
                    for(View v:views())if(v instanceof EditText search&&search.getHint()!=null
                            &&activity.getString(R.string.search_hosts).contentEquals(search.getHint())
                            &&!name.contentEquals(search.getText()))search.setText(name);
                    return false;
                });
                password();
                stage("verify fixture host");
                until(()->click(activity.getString(R.string.trust)));
                stage("confirm new terminal on empty host");
                until(()->item(activity.getString(R.string.create)));
                if(!autoInstall){
                    stage("approve fixture install");
                    until(()->click(activity.getString(R.string.install)));
                }
                stage("wait for shell");
                until(()->contains("test session") && activity.pane.getWidth()>0);
                checkOrientation("live session");
                if("yes".equals(params.getString("imageLoop")))imageLoop();
                String profile=activity.current.host.optString("id");
                if(activity.credentials.has(profile)!=automatic)throw new AssertionError("opt in");
                if(!"robotou".equals(activity.current.mode) || activity.current.remote.isEmpty()
                        || activity.current.host.optBoolean("autoInstall")!=autoInstall)throw new AssertionError("robotou mode");
                if(keyLogin){
                    stage("keyboard");
                    captureTerminal("fixture-terminal.png");
                    holdDirections();
                    swipeDownOnPad();
                    directionPicker(true);
                    runOnMainSync(this::keyboardTest);
                    previews();
                    until(()->activity.hasWindowFocus());
                    tapKeyboard();
                    passwordPrompt();
                    stage("left-handed session");
                    TerminalPane originalPane=activity.pane;
                    if(!keepsScreenOn(activity))throw new AssertionError("global session timer");
                    toggleLayout("•••");
                    runOnMainSync(()->{
                        if(originalPane!=activity.pane||!firstControl("•••"))throw new AssertionError("session controls");
                        keyboardTest();
                    });
                    captureTerminal("fixture-left.png");
                    directionPicker(true);
                    features();
                    toggleLayout("•••");
                    if(!keepsScreenOn(activity))throw new AssertionError("timer lost after layout");
                    if(HandedRow.enabled(activity)||activity.pane!=originalPane)throw new AssertionError("layout restore");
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
                String label=activity.current.label(),remote=activity.current.remote;
                String library=activity.getSharedPreferences("library",0).getString("data","");
                if(library.contains(remote)||library.contains(activity.current.id))
                    throw new AssertionError("new robotou record persisted");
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
                boolean relocate=automatic && !"yes".equals(params.getString("stream"));
                if(relocate){
                    stage("relocate using an IPv4-mapped address and the original pin");
                    until(()->{
                        for(View v:views())if(v.getTag() instanceof org.json.JSONObject h
                                &&profile.equals(h.optString("id"))&&v.isLongClickable())return v.performLongClick();
                        return false;
                    });
                    until(()->item(activity.getString(R.string.relocate)));
                    until(()->{
                        for(View v:views())if(v instanceof EditText f
                                &&activity.getString(R.string.host_address).contentEquals(f.getHint()==null?"":f.getHint())){
                            f.setText("::ffff:10.0.2.2");return accept();
                        }
                        return false;
                    });
                }else until(()->click(name));
                if(!automatic&&!keyLogin)password();
                if(!automatic&&!keyLogin){
                    stage("view saved workspaces without opening a terminal");
                    until(()->click(activity.getString(R.string.saved_workspaces)));
                    until(()->{
                        for(View v:views())if(v instanceof TextView t&&
                                activity.getString(R.string.workspaces_empty).contentEquals(t.getText()))
                            return accept();
                        return false;
                    });
                }
                stage("discover original shell without a local record");
                until(()->{
                    for(View v:views())if(v instanceof ListView list){
                        for(int i=1;i<list.getCount();i++){
                            String row=list.getItemAtPosition(i).toString();
                            if(row.contains(remote.substring(remote.length()-8)) && row.contains("\n"))
                                return list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));
                        }
                    }
                    return false;
                });
                stage("resume");
                until(()->contains("finished"));
                if(!remote.equals(activity.current.remote))throw new AssertionError("wrong session");
                if(relocate&&(!"10.0.2.2".equals(activity.current.host.optString("host"))
                        ||!"::ffff:10.0.2.2".equals(activity.current.host.optString("dial"))
                        ||!activity.credentials.has(profile)))throw new AssertionError("relocation lost identity");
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
            if(keyLogin)setScreen(activity.getString(R.string.screen_system),false);
            result.putString("native","ok");finish(-1,result);
        }catch(Throwable e){result.putString("failure",step+" "+e.getClass().getSimpleName());finish(0,result);}
    }
}
