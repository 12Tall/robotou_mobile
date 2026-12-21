package io.github.robotou.ssh;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Insets;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.IntUnaryOperator;
import static android.bluetooth.BluetoothHidDevice.*;
import static android.bluetooth.BluetoothProfile.*;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Foreground input deck. Each session uses exactly one of Bluetooth HID, local USB Gadget or LAN. */
public final class BluetoothInputActivity extends Activity {
    private static final int PERMISSIONS=1, ENABLE=2, PAIR=3, ADVERTISE=4, SCAN=5, SYSTEM_PAIR=6;
    private final Handler main=new Handler(Looper.getMainLooper());
    private NetworkInput network;
    private UsbGadgetInput usb;
    private GamepadView game;
    private BluetoothAdapter adapter;
    private Link link;
    private BluetoothSearch search;
    private boolean showPaired;
    private TextView status;
    private Button action;
    private InputDeck deck;
    private Button letters,symbols,stop,stick,trackpad;
    private static final String KEY_VIBRATION="btKeyVibration";
    private static final String TOUCHPAD="padTouchpad";
    private static final String HOLD_SPEED="padHoldSpeed",DRAG_LOW="padDragLow",DRAG_HIGH="padDragHigh";
    private boolean active,started,keyVibration;
    private void online(boolean value){if(game!=null)game.online(value);else deck.online(value);}
    private void resetInput(){if(game!=null)game.reset();else deck.reset();}
    private void mode(boolean showSymbols){
        resetInput();
        deck.symbols(showSymbols);
        letters.setTextColor(showSymbols?palette.mute:palette.highlight);
        symbols.setTextColor(showSymbols?palette.highlight:palette.mute);
    }
    private void pointerMode(boolean touchpad){
        deck.touchpad(touchpad);
        stick.setSelected(!touchpad);trackpad.setSelected(touchpad);
        stick.setTextColor(touchpad?palette.mute:palette.highlight);
        trackpad.setTextColor(touchpad?palette.highlight:palette.mute);
    }
    private Button pointerOption(int label,boolean touchpad){
        Button option=control(getString(label),()->{
            pointerMode(touchpad);
            getSharedPreferences("library",MODE_PRIVATE).edit().putBoolean(TOUCHPAD,touchpad).apply();
        });
        option.setMinWidth(dp(44));
        return option;
    }
    private long visibleUntil;
    private final Runnable tick=this::refresh;
    private final BroadcastReceiver radio=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction()))startLink();
            else if(BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(intent.getAction())&&link!=null&&granted()){
                Parcelable extra=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if(extra instanceof BluetoothDevice device)link.bondChanged(device);
            }
        }
    };

    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(Appearance.localized(base));
    }
    @Override protected void onCreate(Bundle state){
        setTheme(palette.style);
        super.onCreate(state);
        palette.window(this);
        if(getResources().getConfiguration().smallestScreenWidthDp<600)
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        boolean gadget=getIntent().getBooleanExtra("usbHid",false);
        boolean lan=!gadget&&getIntent().getBooleanExtra("network",false);
        boolean controller=!lan&&getIntent().getBooleanExtra("game",false);
        if(!lan&&!gadget){
            BluetoothManager manager=getSystemService(BluetoothManager.class);
            adapter=manager==null?null:manager.getAdapter();
        }
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(palette.bg);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            body.setOnApplyWindowInsetsListener((v,insets)->{
                Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(b.left,b.top,b.right,b.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout bar=new HandedRow(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back=control("‹",this::finish);
        back.setTextSize(28);back.setContentDescription(getString(R.string.hosts));
        bar.addView(back,dp(44),MATCH_PARENT);
        status=new TextView(this);
        status.setMinWidth(0);status.setMaxLines(2);status.setTextSize(13);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(status,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        action=control("",this::manage);
        bar.addView(action);
        stop=control("■",()->{started=false;closeLink();refresh();});
        stop.setContentDescription(getString(R.string.bt_stop));
        bar.addView(stop,dp(38),MATCH_PARENT);
        if(!controller){
            letters=control("ABC",()->mode(false));letters.setContentDescription(getString(R.string.bt_keys));
            symbols=control("#+=",()->mode(true));symbols.setContentDescription(getString(R.string.bt_symbols));
            bar.addView(letters);bar.addView(symbols);
            if(!lan&&!gadget){
                Button quick=control("⚡",()->new QuickKeys(this,deck).show());
                quick.setContentDescription(getString(R.string.quick_keys));
                bar.addView(quick,dp(42),MATCH_PARENT);
            }
            stick=pointerOption(R.string.pad_drag,false);
            trackpad=pointerOption(R.string.pad_touchpad,true);
            bar.addView(stick);bar.addView(trackpad);
        }
        Button help=control("?",this::showHelp);
        help.setContentDescription(getString(R.string.help));
        bar.addView(help,dp(42),MATCH_PARENT);
        body.addView(bar,MATCH_PARENT,dp(46));
        SharedPreferences prefs=getSharedPreferences("library",MODE_PRIVATE);
        keyVibration=prefs.getBoolean(KEY_VIBRATION,false);
        Runnable feedback=()->keyFeedback(body);
        if(controller){
            game=new GamepadView(this,this::send,feedback);
            body.addView(game,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        }else{
            deck=new InputDeck(this,this::send,feedback);
            pointerMode(prefs.getBoolean(TOUCHPAD,false));
            deck.pointer.speed(prefs.getInt(HOLD_SPEED,HoldPointer.DEFAULT));
            deck.pointer.high(prefs.getInt(DRAG_HIGH,HoldPointer.DEFAULT_HIGH));
            deck.pointer.low(prefs.getInt(DRAG_LOW,HoldPointer.DEFAULT_LOW));
            body.addView(deck,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
            mode(false);
        }
        if(gadget){
            usb=new UsbGadgetInput(this,status,action,stop,controller,this::online);
        }else if(lan){
            network=new NetworkInput(this,status,action,stop,deck,body,bar);
            if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
        }
        setContentView(body);
    }
    @Override public void onBackPressed(){
        if(network==null||!network.collapse())super.onBackPressed();
    }
    void keyFeedback(View source){
        if(keyVibration)source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }
    private void speedSlider(LinearLayout body,int title,String key,int min,int value,IntUnaryOperator set){
        Context context=body.getContext();
        LinearLayout row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=new TextView(context);
        label.setTextSize(15);
        label.setText(getString(title,value));
        row.addView(label,new LinearLayout.LayoutParams(0,WRAP_CONTENT,2));
        SeekBar slider=new SeekBar(context);
        slider.setTag(key);
        slider.setId(View.generateViewId());
        label.setLabelFor(slider.getId());
        slider.setMax((HoldPointer.MAX-min)/HoldPointer.STEP);
        slider.setProgress((value-min)/HoldPointer.STEP);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
                int requested=min+progress*HoldPointer.STEP;
                int percent=set.applyAsInt(requested);
                if(percent!=requested){
                    bar.setProgress((percent-min)/HoldPointer.STEP);
                    return;
                }
                label.setText(getString(title,percent));
                getSharedPreferences("library",MODE_PRIVATE).edit().putInt(key,percent).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        row.addView(slider,new LinearLayout.LayoutParams(0,dp(48),3));
        body.addView(row,MATCH_PARENT,WRAP_CONTENT);
    }
    @SuppressWarnings("deprecation")
    static boolean hasVibration(Context context){
        Vibrator vibrator=context.getSystemService(Vibrator.class);
        return vibrator!=null&&vibrator.hasVibrator();
    }
    private void showHelp(){
        resetInput();
        HandedDialog dialog=new HandedDialog(this);
        Context context=dialog.getContext();
        ScrollView scroll=new ScrollView(context);
        LinearLayout body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20),0,dp(20),dp(8));
        scroll.addView(body);
        CheckBox vibration=new CheckBox(context);
        vibration.setText(R.string.bt_key_vibration);
        vibration.setMinHeight(dp(48));
        vibration.setChecked(keyVibration);
        vibration.setOnCheckedChangeListener((button,checked)->{
            keyVibration=checked;
            getSharedPreferences("library",MODE_PRIVATE).edit().putBoolean(KEY_VIBRATION,checked).apply();
            keyFeedback(button);
        });
        if(hasVibration(this))body.addView(vibration,MATCH_PARENT,WRAP_CONTENT);
        if(game==null){
            Button layout=new Button(context);
            layout.setAllCaps(false);
            layout.setText(getString(R.string.key_layout,deck.keycaps().title));
            layout.setOnClickListener(v->{
                Keycaps[] choices=Keycaps.values();
                String[] labels=new String[choices.length];
                for(Keycaps choice:choices)labels[choice.ordinal()]=choice.title;
                new HandedDialog(this).setTitle(R.string.bt_keys)
                        .setSingleChoiceItems(labels,deck.keycaps().ordinal(),(d,i)->{
                            deck.keycaps(choices[i]);
                            layout.setText(getString(R.string.key_layout,deck.keycaps().title));
                            d.dismiss();
                        }).setNegativeButton(android.R.string.cancel,null).show();
            });
            body.addView(layout,MATCH_PARENT,WRAP_CONTENT);
            TextView layoutHint=new TextView(context);
            layoutHint.setText(R.string.key_layout_hint);
            body.addView(layoutHint);
            HoldPointer pointer=deck.pointer;
            speedSlider(body,R.string.pad_drag_speed,HOLD_SPEED,HoldPointer.MIN,pointer.speed(),pointer::speed);
            speedSlider(body,R.string.pad_drag_low,DRAG_LOW,0,pointer.low(),pointer::low);
            speedSlider(body,R.string.pad_drag_high,DRAG_HIGH,0,pointer.high(),pointer::high);
            TextView hint=new TextView(context);
            hint.setText(getString(R.string.pad_drag_hint,HoldPointer.DEFAULT));
            hint.setPadding(0,0,0,dp(12));
            body.addView(hint);
        }
        TextView instructions=new TextView(context);
        instructions.setTextSize(16);
        int title=network!=null?R.string.net_title:R.string.bt_title;
        if(usb!=null){
            title=game!=null?R.string.usb_game:R.string.usb_keys;
            instructions.setText(usb.help());
        }else if(game!=null){
            title=R.string.bt_game;
            instructions.setText(R.string.bt_game_help);
        }else if(network!=null)instructions.setText(PairDialog.canScan(this)?R.string.net_help:R.string.net_manual);
        else instructions.setText(R.string.bt_help);
        body.addView(instructions);
        dialog.setTitle(title).setView(scroll)
                .setNeutralButton(HandedRow.label(this),(d,i)->{resetInput();HandedRow.toggle(this);})
                .setPositiveButton(android.R.string.ok,null).show();
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button control(String title,Runnable press){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(title);b.setAllCaps(false);b.setTextColor(palette.accent);b.setTextSize(13);b.setSingleLine();
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(6),0,dp(6),0);
        b.setOnClickListener(v->press.run());
        return b;
    }
    private boolean granted(){
        return Build.VERSION.SDK_INT<31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PERMISSION_GRANTED;
    }
    private boolean enabled(){
        try{return adapter!=null&&granted()&&adapter.isEnabled();}
        catch(SecurityException denied){return false;}
    }
    @Override public void onUserInteraction(){
        super.onUserInteraction();
        ScreenAwake.interaction(this);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)ScreenAwake.interaction(this);
    }
    @Override protected void onStart(){
        super.onStart();
        active=true;
        if(usb!=null){usb.start();return;}
        if(network!=null){network.choose();return;}
        IntentFilter filter=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(radio,filter,RECEIVER_EXPORTED);
        else registerReceiver(radio,filter);
        startLink();
    }
    @Override protected void onPause(){
        resetInput();
        super.onPause();
    }
    @Override protected void onStop(){
        active=false;started=false;
        if(usb!=null)usb.close();
        else if(network!=null)network.close();
        else unregisterReceiver(radio);
        closeLink();
        main.removeCallbacksAndMessages(null);
        super.onStop();
    }
    private void startLink(){
        if(!active)return;
        if(!started||!enabled())closeLink();
        else if(link==null){
            link=new Link();
            link.start();
        }
        refresh();
    }
    private void closeLink(){
        if(search!=null){search.close();search=null;}
        if(link!=null){
            online(false);
            link.close();
            link=null;
        }
    }
    private void refresh(){
        if(!active)return;
        main.removeCallbacks(tick);
        BluetoothDevice selected=link!=null&&link.registered&&!link.failed&&enabled()?link.session.target():null;
        boolean connected=selected!=null;
        online(connected);
        if(connected&&game==null)deck.leds(link.session.leds());
        stop.setVisibility(started?View.VISIBLE:View.GONE);
        status.setTextColor(connected?palette.highlight:palette.mute);
        action.setEnabled(true);
        action.setText(R.string.reconnect);
        if(adapter==null){
            status.setText(R.string.bt_unavailable);action.setEnabled(false);
        }else if(!started){
            status.setText(R.string.bt_idle);action.setText(R.string.bt_enable);
        }else if(!granted()){
            status.setText(R.string.bt_permission);action.setText(R.string.bt_enable);
        }else if(!enabled()){
            status.setText(game==null?R.string.bt_title:R.string.bt_game);action.setText(R.string.bt_enable);
        }else if(link==null||link.failed)status.setText(R.string.bt_unavailable);
        else if(!link.registered||link.pending!=null){
            if(game==null&&link.pending!=null){
                int label=link.outgoing.pairing(link.pending)?R.string.bt_bonding:R.string.bt_dial;
                status.setText(getString(label,deviceName(link.pending)));
            }else status.setText(R.string.bt_wait);
            action.setEnabled(false);
        }else if(connected){
            status.setText(getString(R.string.bt_active,deviceName(selected)));
            action.setText(R.string.bt_devices);
        }else if(game==null){
            status.setText(R.string.bt_choose);
            action.setText(R.string.bt_devices);
        }else if(link.pairedDuringDiscovery!=null){
            status.setText(getString(R.string.bt_paired,deviceName(link.pairedDuringDiscovery)));
            action.setText(R.string.bt_devices);
        }else{
            long seconds=(visibleUntil-SystemClock.elapsedRealtime()+999)/1000;
            String name;
            try{name=adapter.getName();}catch(SecurityException denied){name=null;}
            String label=seconds>0
                    ?getString(R.string.bt_ready,name==null?"Android":name)+" · "+seconds+"s"
                    :getString(R.string.bt_devices)+" → "+getString(R.string.bt_pair);
            status.setText(label);
            if(seconds>0)main.postDelayed(tick,1000);
            action.setText(R.string.bt_devices);
        }
    }
    private SharedPreferences deviceNames(){
        return getSharedPreferences("btDeviceNames",MODE_PRIVATE);
    }
    private String deviceName(BluetoothDevice device){
        String alias=deviceNames().getString(device.getAddress(),null);
        if(alias!=null)return alias;
        try{
            String name=device.getName();
            return name==null?device.getAddress():name;
        }catch(SecurityException denied){return getString(R.string.connected);}
    }
    private void manage(){
        if(!started){
            new HandedDialog(this).setTitle(R.string.bt_enable).setMessage(R.string.bt_role)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.bt_enable,(d,i)->{started=true;manage();}).show();
            return;
        }
        try{
            if(!granted())requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},PERMISSIONS);
            else if(!enabled())startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE);
            else if(link==null||link.failed){
                BluetoothDevice retry=game==null&&link!=null?link.session.target():null;
                closeLink();
                startLink();
                if(link!=null)link.retry=retry;
            }
            else{
                resetInput();
                devices(link,new ArrayList<>(adapter.getBondedDevices()));
            }
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private boolean canChoose(Link current,BluetoothDevice expected){
        return active&&current!=null&&link==current&&current.registered&&!current.failed&&current.pending==null
                &&Objects.equals(expected,current.session.target());
    }
    private void devices(Link current,List<BluetoothDevice> devices){
        BluetoothDevice selected=current.session.target();
        if(selected!=null&&!devices.contains(selected))devices.add(selected);
        devices.sort(Comparator.comparing((BluetoothDevice d)->!d.equals(selected))
                .thenComparing(this::deviceName).thenComparing(BluetoothDevice::getAddress));
        List<String> labels=new ArrayList<>();
        for(BluetoothDevice device:devices)
            labels.add((device.equals(selected)?"✓ ":"")+deviceName(device)+" · "+device.getAddress().substring(12));
        labels.add(getString(game==null?R.string.bt_find:R.string.bt_pair));
        var picker=new HandedDialog(this).setTitle(R.string.bt_devices);
        if(selected!=null)picker.setNeutralButton(R.string.bt_phone_reconnect,(d,i)->{
            if(canChoose(current,selected))current.disconnect(selected,false);
        });
        picker.setItems(labels.toArray(new String[0]),(d,i)->{
            if(!canChoose(current,selected))return;
            if(i==devices.size()){
                if(selected==null)discover();
                else current.disconnect(null,true);
                return;
            }
            BluetoothDevice device=devices.get(i);
            boolean same=device.equals(selected);
            int action=same?R.string.disconnect:selected!=null?R.string.bt_switch:
                    game==null?R.string.bt_phone_connect:R.string.connect;
            new HandedDialog(this).setTitle(labels.get(i))
                    .setItems(new String[]{getString(action),getString(R.string.rename)},(dialog,choice)->{
                        if(!canChoose(current,selected))return;
                        if(choice==1)renameDevice(device);
                        else if(selected==null)current.connect(device);
                        else current.disconnect(same?null:device,false);
                    }).show();
        }).show();
    }
    void renameDevice(BluetoothDevice device){
        String address=device.getAddress();
        EditText field=new EditText(this);
        field.setSingleLine();
        field.setHint(R.string.name_default);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        field.setText(deviceNames().getString(address,""));
        field.selectAll();
        new HandedDialog(this).setTitle(getString(R.string.rename)+" · "+deviceName(device))
                .setMessage(R.string.bt_alias_hint).setView(field)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.save,(d,i)->{
                    String alias=field.getText().toString().replace('\n',' ').replace('\r',' ').trim();
                    SharedPreferences.Editor edit=deviceNames().edit();
                    if(alias.isEmpty())edit.remove(address);else edit.putString(address,alias);
                    edit.apply();
                    refresh();
                }).show();
    }
    private void systemPair(){
        if(!started||!active||game!=null)return;
        try{
            startActivityForResult(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS),SYSTEM_PAIR);
        }catch(ActivityNotFoundException|SecurityException unavailable){unavailable();}
    }
    private void pairOnPhone(Link current){
        if(!canChoose(current,null))return;
        if(Build.VERSION.SDK_INT<31){
            new HandedDialog(this).setMessage(R.string.bt_system_pair)
                    .setPositiveButton(R.string.settings,(d,i)->systemPair())
                    .setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN},SCAN);
            return;
        }
        if(search!=null)search.close();
        search=new BluetoothSearch(this,adapter,device->{
            if(!canChoose(current,null))return;
            new HandedDialog(this).setTitle(deviceName(device)).setMessage(device.getAddress())
                    .setPositiveButton(R.string.bt_pair_connect,(d,i)->{
                        if(canChoose(current,null))current.pair(device);
                    }).setNegativeButton(android.R.string.cancel,null).show();
        },this::systemPair);
        search.open();
    }
    private void discover(){
        if(!active||!started||link==null||!link.registered||link.failed||link.pending!=null
                ||link.session.target()!=null)return;
        try{
            if(game==null){pairOnPhone(link);return;}
            if(Build.VERSION.SDK_INT>=31&&checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)!=PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_ADVERTISE},ADVERTISE);
                return;
            }
            link.pairedDuringDiscovery=null;
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120),PAIR);
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private void unavailable(){Toast.makeText(this,R.string.bt_unavailable,Toast.LENGTH_LONG).show();}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==PairDialog.CAMERA&&network!=null){
            network.permission(results.length>0&&results[0]==PERMISSION_GRANTED);return;
        }
        if(code==SCAN){
            if(!started||link==null||game!=null)return;
            if(results.length>0&&results[0]==PERMISSION_GRANTED)discover();
            else new HandedDialog(this).setMessage(R.string.bt_system_pair)
                    .setPositiveButton(R.string.settings,(d,i)->systemPair())
                    .setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        if(code==ADVERTISE){
            if(started&&results.length>0&&results[0]==PERMISSION_GRANTED)discover();
            return;
        }
        if(code!=PERMISSIONS)return;
        if(granted())manage();
        else new HandedDialog(this).setMessage(R.string.bt_permission)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.settings,(d,i)->startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+getPackageName())))).show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==SYSTEM_PAIR){
            started=true;
            showPaired=true;
            startLink();
            if(link!=null)link.showPairedIfReady();
            return;
        }
        if(code==PAIR&&result>0){
            started=true;
            visibleUntil=SystemClock.elapsedRealtime()+result*1000L;
        }
        if(code==ENABLE)started=result==RESULT_OK;
        if(code==PAIR||code==ENABLE)startLink();
    }
    private void send(int id,byte[] report){
        if(usb!=null)usb.send(id,report);
        else if(network!=null)network.send(id,report);
        else if(link!=null)link.send(id,report);
    }

    /** A new callback instance per profile acquisition prevents stale callbacks on return. */
    private final class Link extends BluetoothHidDevice.Callback implements BluetoothProfile.ServiceListener {
        BluetoothHidDevice hid;
        final HidSession<BluetoothDevice> session=new HidSession<>(game!=null);
        BluetoothDevice pending,pairedDuringDiscovery,retry;
        final HidConnect<BluetoothDevice> outgoing=new HidConnect<>(game!=null);
        final Runnable dial=this::dialIfIdle;
        boolean registered,failed,requested,pairAfterDisconnect;
        final Runnable timeout=()->{
            if(link!=this)return;
            cancelDial();
            if(!registered)failed=true;
            if(pending!=null){
                if(game==null&&!session.disconnecting()){
                    if(hid!=null)reject(pending);
                    Toast.makeText(BluetoothInputActivity.this,R.string.bt_connect_error,Toast.LENGTH_LONG).show();
                }else{failed=true;unavailable();}
                session.clear();pending=null;pairAfterDisconnect=false;
            }
            refresh();
        };
        private void cancelDial(){
            main.removeCallbacks(dial);
            outgoing.clear();
        }
        void start(){
            try{
                if(adapter.getProfileProxy(BluetoothInputActivity.this,this,HID_DEVICE))
                    main.postDelayed(timeout,10000);
                else failed=true;
            }catch(SecurityException|IllegalStateException error){failed=true;}
        }
        @Override public void onServiceConnected(int profile,BluetoothProfile proxy){
            if(link!=this||!active){adapter.closeProfileProxy(profile,proxy);return;}
            hid=(BluetoothHidDevice)proxy;
            try{
                var sdp=game==null
                        ?new BluetoothHidDeviceAppSdpSettings("robotou","Keyboard & Mouse","12Tall",
                            SUBCLASS1_COMBO,HidReports.DESCRIPTOR)
                        :new BluetoothHidDeviceAppSdpSettings("robotou Gamepad","Gamepad","12Tall",
                            SUBCLASS2_GAMEPAD,HidReports.GAMEPAD_DESCRIPTOR);
                requested=hid.registerApp(sdp,null,null,getMainExecutor(),this);
                failed=!requested;
            }catch(SecurityException|IllegalStateException error){failed=true;}
            refresh();
        }
        @Override public void onServiceDisconnected(int profile){
            if(link!=this)return;
            cancelDial();
            main.removeCallbacks(timeout);
            session.clear();pending=null;pairAfterDisconnect=false;registered=false;failed=true;refresh();
        }
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean ok){
            if(link!=this||(ok&&registered))return;
            cancelDial();
            main.removeCallbacks(timeout);
            registered=ok;failed=!ok;pending=null;pairAfterDisconnect=false;
            if(!ok){session.clear();refresh();return;}
            try{
                for(BluetoothDevice device:hid.getConnectedDevices())connected(device);
            }catch(SecurityException|IllegalStateException denied){failed=true;}
            refresh();
            if(retry!=null){
                BluetoothDevice device=retry;
                retry=null;
                connect(device);
            }else showPairedIfReady();
        }
        void showPairedIfReady(){
            if(!showPaired||!canChoose(this,null))return;
            showPaired=false;
            manage();
        }
        private void reject(BluetoothDevice device){
            try{hid.disconnect(device);}catch(SecurityException|IllegalStateException ignored){}
        }
        private boolean accepts(BluetoothDevice device){
            return link==this&&registered&&!failed&&outgoing.accepts(device,session.target())&&session.accepts(device);
        }
        private void connected(BluetoothDevice device){
            if(!accepts(device)||!session.join(device)){
                // An unsolicited connection, including one found at registration,
                // must never become the keyboard target.
                reject(device);
                return;
            }
            cancelDial();
            main.removeCallbacks(timeout);pending=null;pairedDuringDiscovery=null;visibleUntil=0;
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(link!=this||device==null)return;
            if(state==STATE_CONNECTED&&registered&&!failed)connected(device);
            else if(state==STATE_CONNECTING&&outgoing.hostConnecting(device))main.removeCallbacks(dial);
            else if(state==STATE_DISCONNECTED){
                if(outgoing.pairing(device))return;
                if(outgoing.waiting(device)){
                    if(game==null)dialIfIdle();
                    return;
                }
                // An old disconnect can arrive twice during a same-host reconnect.
                if(game==null&&outgoing.initiated(device)){
                    try{
                        int actual=hid.getConnectionState(device);
                        if(actual==STATE_CONNECTING||actual==STATE_CONNECTED)return;
                    }catch(SecurityException|IllegalStateException denied){}
                    cancelDial();
                }
                boolean leaving=session.disconnecting();
                BluetoothDevice next=session.leave(device);
                if(device.equals(pending)){
                    pending=null;main.removeCallbacks(timeout);
                    if(next!=null)connect(next);
                    else if(pairAfterDisconnect){pairAfterDisconnect=false;discover();}
                    else if(!leaving)connectError();
                }
            }
            refresh();
        }
        @Override public void onVirtualCableUnplug(BluetoothDevice device){
            if(link!=this)return;
            if(outgoing.waiting(device)||outgoing.pairing(device)||outgoing.initiated(device))cancelDial();
            onConnectionStateChanged(device,STATE_DISCONNECTED);
        }
        void pair(BluetoothDevice device){
            try{
                int bond=device.getBondState();
                if(bond==BluetoothDevice.BOND_BONDED){connect(device);return;}
                if(bond==BluetoothDevice.BOND_BONDING||device.createBond()){
                    pending=device;
                    outgoing.pair(device);
                    main.postDelayed(timeout,60000);
                    refresh();
                    return;
                }
            }catch(SecurityException|IllegalStateException denied){}
            checkPairing();
        }
        void bondChanged(BluetoothDevice device){
            if(game==null){
                if(!device.equals(pending)&&!device.equals(session.target()))return;
                int bond;
                try{bond=device.getBondState();}
                catch(SecurityException|IllegalStateException denied){return;}
                if(outgoing.pairing(device)&&bond==BluetoothDevice.BOND_BONDED){
                    cancelPendingConnect(device);
                    connect(device);
                }else if(bond==BluetoothDevice.BOND_NONE&&!session.disconnecting()){
                    cancelPendingConnect(device);
                    pairAfterDisconnect=false;
                    session.clear();
                    checkPairing();
                    refresh();
                }
                return;
            }
            boolean discovering=visibleUntil>SystemClock.elapsedRealtime()&&session.target()==null;
            if(!discovering&&!device.equals(pairedDuringDiscovery)&&!outgoing.waiting(device))return;
            // Treat broadcasts only as a hint. Never initiate a connection from one.
            int bond;
            try{bond=device.getBondState();}
            catch(SecurityException|IllegalStateException ignored){return;}
            if(bond==BluetoothDevice.BOND_BONDED){
                if(discovering){
                    pairedDuringDiscovery=device;
                    visibleUntil=0;
                }
            }else{
                if(device.equals(pairedDuringDiscovery))pairedDuringDiscovery=null;
                if(outgoing.waiting(device)){
                    cancelPendingConnect(device);
                    checkPairing();
                }
            }
            refresh();
        }
        private boolean paired(BluetoothDevice device){
            try{
                if(device.getBondState()==BluetoothDevice.BOND_BONDED)return true;
                checkPairing();
            }catch(SecurityException|IllegalStateException denied){unavailable();}
            return false;
        }
        private void checkPairing(){
            Toast.makeText(BluetoothInputActivity.this,R.string.bt_check_pairing,Toast.LENGTH_LONG).show();
        }
        void connect(BluetoothDevice device){
            if(pending!=null||!registered||failed||!session.begin(device))return;
            if(!paired(device)){session.leave(device);refresh();return;}
            pending=device;
            outgoing.queue(device);
            main.postDelayed(timeout,15000);
            if(game==null)dialIfIdle();
            else main.postDelayed(dial,HidConnect.GAMEPAD_GRACE_MS);
            refresh();
        }
        private void dialIfIdle(){
            BluetoothDevice device=pending;
            if(link!=this||!active||!registered||failed||!outgoing.waiting(device))return;
            try{
                switch(outgoing.take(device,device.getBondState(),hid.getConnectionState(device))){
                    case IGNORE,WAIT -> {return;}
                    case ADOPT -> {connected(device);refresh();return;}
                    case CHECK_BOND -> checkPairing();
                    case BUSY -> connectError();
                    case DISCONNECT -> {
                        if(hid.disconnect(device))return;
                        connectError();
                    }
                    case CONNECT -> {
                        if(hid.connect(device))return;
                        connectError();
                    }
                }
            }catch(SecurityException|IllegalStateException denied){connectError();}
            cancelPendingConnect(device);
            refresh();
        }
        private void connectError(){
            if(game!=null)unavailable();
            else Toast.makeText(BluetoothInputActivity.this,R.string.bt_connect_error,Toast.LENGTH_LONG).show();
        }
        private void cancelPendingConnect(BluetoothDevice device){
            cancelDial();
            main.removeCallbacks(timeout);
            session.leave(device);pending=null;
        }
        void disconnect(BluetoothDevice next,boolean pair){
            BluetoothDevice device=session.target();
            if(device==null||pending!=null||(next!=null&&!paired(next)))return;
            // Release all controls before switching hosts.
            online(false);
            try{
                if(hid.disconnect(device)){
                    session.disconnectTo(next);
                    pending=device;pairAfterDisconnect=pair;
                    main.postDelayed(timeout,15000);refresh();return;
                }
            }catch(SecurityException|IllegalStateException ignored){}
            refresh();unavailable();
        }
        void send(int id,byte[] data){
            BluetoothDevice device=session.target();
            if(device==null||!registered||failed)return;
            try{
                if(hid.sendReport(device,id,session.packet(id,data))){
                    session.sent(id,data);return;
                }
            }catch(SecurityException|IllegalStateException ignored){}
            failed=true;
            main.post(()->{
                if(link!=this)return;
                refresh();
                status.setText(R.string.bt_send_failed);
                Toast.makeText(BluetoothInputActivity.this,R.string.bt_send_failed,Toast.LENGTH_LONG).show();
            });
        }
        @Override public void onSetProtocol(BluetoothDevice device,byte protocol){
            if(!accepts(device))return;
            if(game!=null)return;
            if(protocol!=PROTOCOL_BOOT_MODE&&protocol!=PROTOCOL_REPORT_MODE)return;
            session.protocol(device,protocol==PROTOCOL_BOOT_MODE);
            resetInput();
        }
        @Override public void onGetReport(BluetoothDevice device,byte type,byte id,int size){
            if(!accepts(device))return;
            byte[] report=type==REPORT_TYPE_INPUT?session.input(id):null;
            if(game==null&&type==REPORT_TYPE_OUTPUT&&id==HidReports.KEYBOARD)report=new byte[]{session.leds()};
            try{
                if(report==null)hid.reportError(device,ERROR_RSP_INVALID_RPT_ID);
                else hid.replyReport(device,type,id,size>0&&size<report.length?Arrays.copyOf(report,size):report);
            }catch(SecurityException|IllegalStateException ignored){}
        }
        @Override public void onSetReport(BluetoothDevice device,byte type,byte id,byte[] data){
            if(!accepts(device))return;
            boolean ok=type==REPORT_TYPE_OUTPUT&&session.updateLeds(device,id,data);
            if(ok&&game==null)deck.leds(session.leds());
            try{hid.reportError(device,ok?ERROR_RSP_SUCCESS:ERROR_RSP_UNSUPPORTED_REQ);}
            catch(SecurityException|IllegalStateException ignored){}
        }
        @Override public void onInterruptData(BluetoothDevice device,byte id,byte[] data){
            if(game==null&&accepts(device)&&session.updateLeds(device,id,data))deck.leds(session.leds());
        }
        void close(){
            boolean dialing=outgoing.initiated(pending);
            cancelDial();
            main.removeCallbacks(timeout);
            if(hid==null)return;
            if(game==null){
                if(session.target()!=null)reject(session.target());
                else if(dialing)reject(pending);
            }
            try{
                if(requested)hid.unregisterApp();
            }catch(SecurityException|IllegalStateException ignored){}
            adapter.closeProfileProxy(HID_DEVICE,hid);
            pending=null;
        }
    }
}
