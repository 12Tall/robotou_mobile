package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.termux.view.TerminalPane;
import org.json.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.TerminalSignals.Signal;

public final class NativeActivity extends SshActivity {
    static Palette palette=Palette.CLASSIC;
    private android.content.res.Resources localized;
    private android.os.LocaleList shownLocales;
    @Override public android.content.res.Resources getResources(){
        return localized!=null?localized:super.getResources();
    }
    private void updateResources(){
        Context base=getBaseContext();
        Context selected=Appearance.localized(base);
        localized=selected==base?null:selected.getResources();
        shownLocales=getResources().getConfiguration().getLocales();
    }
    // Recreating this Activity would close every SSH transport in SshActivity.onDestroy().
    void refreshAppearance(){
        updateResources();
        Palette next=Appearance.palette(this);
        if(next!=palette){
            int[] before=com.termux.terminal.TerminalColors.COLOR_SCHEME.mDefaultColors.clone();
            palette=next;
            palette.terminalDefaults();
            for(Tab tab:records)if(tab.buffer!=null)tab.buffer.refreshColors(before);
        }
        android.content.res.Resources.Theme theme=getResources().newTheme();
        theme.applyStyle(palette.style,true);
        getTheme().setTo(theme);
        palette.window(this);
        root.setBackgroundColor(palette.bg);
        if(current==null){
            String query=filter==null?"":filter.getText().toString();
            home();
            if(!query.isEmpty())filter.setText(query);
        }else renderSession(current,false);
    }
    static final String ROBOTOU="robotou";
    static final class Tab {
        final String id,mode;
        final JSONObject host;
        String alias="",remote="",state="offline";
        boolean unread,started,automatic,resuming;
        JSONObject legacy;
        String candidate;
        TerminalSignals signals=new TerminalSignals();
        Signal signal=Signal.NONE;
        int attempts;
        long since,outputSerial;
        Runnable timer;
        boolean waiting(){return "waiting".equals(state);}
        SessionShutdown ending;
        SessionLabels labels;
        HostMonitor.Comparison comparison;
        boolean savingLabel;
        TerminalPane.Buffer buffer;
        Tab(JSONObject h,String id,String mode){host=h;this.id=id;this.mode=mode;}
        boolean active(){return switch(state){case "waiting","connecting","installing","opening","online","ending" -> true;default -> false;};}
        boolean persistent(){return !mode.equals("plain");}
        boolean canStartNew(){return started && persistent() && "missing".equals(state) && ending==null;}
        String label(){return !alias.isEmpty()?alias:title(host)+"  ·  "+(remote.isEmpty()?id.substring(27):remote.startsWith("robotou-phone-")?remote.substring(remote.length()-5):remote);}
    }
    private final List<JSONObject> hosts=new ArrayList<>();
    private final List<Tab> records=new ArrayList<>();
    private SharedPreferences store;
    NetworkRoutes routes;
    private HostMonitor monitor;
    private FrameLayout root;
    private HomeRows listing;
    private SideRows sideRows;
    private EditText filter;
    private TextView status,heading;
    private LinearLayout keyboard;
    private LinearLayout sidebar,sideContent;
    private Button sideToggle,sessionTab,fileTab;
    private boolean sideHidden,showFiles;
    private RemoteTree tree;
    private RemoteBrowser browser;
    private ContentPreview preview;
    private SshClipboard clipboard;
    private int documentRequest=1024;
    int nextDocumentRequest(){return ++documentRequest;}
    private Updates updates;
    LanDiscovery discovery;
    private Button retry,newSession,ctrl,shift,alt,tabsButton;
    private ImageButton folder;
    private long lastBuzz=-3000;
    private final Map<Button,String> printable=new LinkedHashMap<>();
    private final Set<String> installingKeys=new HashSet<>();
    Tab current;
    TerminalPane pane;
    private Button splitToggle;
    private SplitTerminals split;

    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private static String id(){return UUID.randomUUID().toString().replace("-","");}
    private static String title(JSONObject h){return h.optString("name").isEmpty()?h.optString("host"):h.optString("name");}
    static String address(JSONObject h){return h.optString("user")+"@"+h.optString("host")+":"+h.optInt("port");}
    private static String displayAddress(JSONObject h){
        return address(h)+(h.has("dial")?" → "+h.optString("dial"):"");
    }
    private static JSONObject json(Object... pairs){
        JSONObject data=new JSONObject();
        try{for(int i=0;i<pairs.length;i+=2)data.put((String)pairs[i],pairs[i+1]);}
        catch(JSONException bad){throw new IllegalArgumentException(bad);}
        return data;
    }
    private void action(JSONObject data){
        try{receive(data);}catch(JSONException|IllegalArgumentException invalid){toast(getString(R.string.invalid_request));}
    }
    @Override protected void onCreate(Bundle saved){
        updateResources();
        setTheme(palette.style);
        super.onCreate(saved);
        palette.window(this);
        updateOrientation();
        credentials=new CredentialStore(this);
        store=getSharedPreferences("library",MODE_PRIVATE);
        routes=new NetworkRoutes(this,store);
        monitor=new HostMonitor(this,store);
        updates=new Updates(this,store);
        root=new FrameLayout(this);
        root.setBackgroundColor(palette.bg);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{
                Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                int gestures=i.getInsets(WindowInsets.Type.systemGestures()).bottom;
                v.setPadding(a.left,a.top,a.right,Math.max(a.bottom,gestures));
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        try{
            JSONObject db=new JSONObject(store.getString("data","{\"hosts\":[],\"records\":[]}"));
            JSONArray all=db.getJSONArray("hosts"),savedTabs=db.getJSONArray("records");
            for(int i=0;i<all.length();i++) hosts.add(all.getJSONObject(i));
            for(int i=0;i<savedTabs.length();i++){
                JSONObject item=savedTabs.getJSONObject(i);
                for(JSONObject h:hosts)if(h.optString("id").equals(item.getString("host"))){
                    Tab tab=new Tab(h,item.getString("id"),item.getString("mode"));
                    if(ROBOTOU.equals(tab.mode))tab.legacy=item;
                    tab.alias=item.optString("alias");tab.remote=item.optString("remote");tab.started=true;records.add(tab);break;
                }
            }
        }catch(JSONException bad){toast(getString(R.string.hosts_read_failed));}
        home();
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
    }
    static JSONArray savedSessions(List<Tab> records){
        JSONArray sessions=new JSONArray();
        for(Tab s:records){
            if(s.legacy!=null)sessions.put(s.legacy);
            else if(s.started&&"tmux".equals(s.mode))
                sessions.put(json("id",s.id,"host",s.host.optString("id"),"mode",s.mode,"alias",s.alias,"remote",s.remote));
        }
        return sessions;
    }
    private void save(){
        store.edit().putString("data",json("hosts",new JSONArray(hosts),"records",savedSessions(records)).toString()).apply();
    }
    LinearLayout box(boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    LinearLayout controls(){
        HandedRow row=new HandedRow(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    void expand(LinearLayout box,View v){
        boolean row=box.getOrientation()==LinearLayout.HORIZONTAL;
        box.addView(v,new LinearLayout.LayoutParams(row?0:MATCH_PARENT,row?WRAP_CONTENT:0,1));
    }
    TextView text(String s,int size,int color){
        TextView v=new TextView(this);
        v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setPadding(dp(8),dp(5),dp(8),dp(5));
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }
    GradientDrawable fill(int color){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;
    }
    Button button(String label,Runnable click){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setText(label);b.setTextColor(palette.accent);b.setTextSize(15);
        b.setMinWidth(dp(48));b.setMinimumWidth(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(10),0,dp(10),0);
        b.setOnClickListener(v->click.run());return b;
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void ask(String title,String note,Runnable yes){
        new HandedDialog(this).setTitle(title).setMessage(note).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,w)->yes.run()).show();
    }
    void menu(String title,String[] labels,Runnable... steps){
        new HandedDialog(this).setTitle(title).setItems(labels,(d,i)->steps[i].run()).show();
    }
    EditText input(String hint,String value,int kind){
        EditText f=new EditText(this);
        f.setHint(hint);f.setInputType(kind);f.setSingleLine();f.setText(value);f.setTextSize(16);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);f.setMinHeight(dp(48));return f;
    }
    private void hideKeyboard(){
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(),0);
    }
    private void retirePane(){
        monitor.detach();
        if(clipboard!=null){clipboard.close();clipboard=null;}
        closePreview();
        clearSide();
        sidebar=sideContent=null;sideToggle=sessionTab=fileTab=null;
        if(browser!=null){browser.close();browser=null;}
        splitToggle=null;
        if(split!=null){split.retire();split=null;}
        else if(pane!=null)pane.retire();
    }
    @Override protected void onDestroy(){
        closeDiscovery();
        updates.cancel();
        retirePane();
        super.onDestroy();
    }
    private LinearLayout toolbox;
    private void leave(){
        closeDiscovery();
        toolbox=null;
        retirePane();
        if(current!=null&&(!current.active()||current.waiting())){
            current.buffer=null;
            if(!current.started||!current.persistent())records.remove(current);
        }
        current=null;pane=null;keyboard=null;ctrl=shift=alt=null;folder=null;printable.clear();retry=null;newSession=null;status=null;
        root.removeAllViews();
    }
    private boolean phone(){return getResources().getConfiguration().smallestScreenWidthDp<600;}
    private void updateOrientation(){
        int wanted=phone()
                ?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                :android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if(getRequestedOrientation()!=wanted)setRequestedOrientation(wanted);
    }
    void home(){
        hideKeyboard();leave();
        LinearLayout body=box(false),header=controls();
        body.setPadding(dp(12),dp(10),dp(12),0);
        TextView brand=text("robotou",23,palette.ink);brand.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        brand.setSingleLine();
        brand.setAutoSizeTextTypeUniformWithConfiguration(14,23,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        expand(header,brand);
        Button settings=button("⚙",()->menu(getString(R.string.global_settings)+" · "+BuildConfig.VERSION_NAME,
                new String[]{getString(R.string.app_language),getString(R.string.app_theme),getString(R.string.terminal_font),getString(R.string.arrange_keys),HandedRow.label(this),getString(R.string.screen_awake),getString(R.string.updates),getString(R.string.activity_alerts),getString(R.string.ssh_routes),getString(R.string.host_monitor),getString(R.string.help),getString(R.string.privacy_policy),getString(R.string.licenses),getString(R.string.support_title),getString(R.string.about_app)},
                ()->Appearance.language(this),()->Appearance.theme(this),()->TerminalFont.show(this),()->new KeyOrder(this,store),()->HandedRow.toggle(this),()->ScreenAwake.show(this),updates::settings,this::alertSettings,()->routes.show(null,null,()->policyChanged(null)),monitor::settings,this::help,this::privacy,this::licenses,this::support,this::about));
        settings.setContentDescription(getString(R.string.settings));header.addView(settings);
        Button add=button(getString(R.string.host_add_short),()->edit(null));
        add.setBackground(fill(palette.accent));add.setTextColor(palette.bg);
        header.addView(add);
        LinearLayout tools=box(false);
        toolbox=tools;
        Button toggle=button(getString(R.string.toolbox),()->{
            boolean open=tools.getVisibility()!=View.VISIBLE;
            if(open)refreshTools();
            tools.setVisibility(open?View.VISIBLE:View.GONE);
            store.edit().putBoolean("toolsExpanded",open).apply();
        });
        header.addView(toggle,header.indexOfChild(settings));
        body.addView(header);
        refreshTools();
        tools.setVisibility(store.getBoolean("toolsExpanded",true)?View.VISIBLE:View.GONE);
        body.addView(tools);
        updates.attach(body);
        filter=input(getString(R.string.search_hosts),"",InputType.TYPE_CLASS_TEXT);
        filter.setVisibility(hosts.isEmpty()?View.GONE:View.VISIBLE);
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){render();}
        });
        LinearLayout search=controls();
        expand(search,filter);
        Button discover=button(getString(R.string.discover_hosts),()->discover(null));
        if(hosts.isEmpty())expand(search,discover);
        else {
            discover.setMaxWidth(getResources().getDisplayMetrics().widthPixels/2);
            search.addView(discover);
        }
        body.addView(search);
        if(hosts.isEmpty()){
            ScrollView scroll=new ScrollView(this);
            LinearLayout empty=box(false);
            TextView mark=text("❯_",42,palette.highlight);mark.setTypeface(Typeface.MONOSPACE);
            mark.setPadding(dp(10),dp(68),0,dp(14));empty.addView(mark);
            empty.addView(text(getString(R.string.first_host),23,palette.ink));
            empty.addView(text(getString(R.string.first_host_hint),15,palette.mute));
            empty.addView(button(getString(R.string.add_host),()->edit(null)));
            scroll.addView(empty);expand(body,scroll);listing=null;
        }else{
            ListView list=new ListView(this);
            list.setDivider(null);list.setDividerHeight(dp(8));list.setItemsCanFocus(true);
            listing=new HomeRows();
            list.setAdapter(listing);expand(body,list);
        }
        root.addView(body);render();
    }
    // Keep only visible cards inflated. The tag and both actions change together on reuse.
    private final class HomeCard {
        final LinearLayout line=controls(),caption=box(false);
        final TextView top=text("",17,palette.ink),summary=text("",13,palette.mute);
        final Button dots=button("•••",this::more);
        HomeCard(){
            line.setTag(this);line.setBackground(fill(palette.card));line.setPadding(dp(5),dp(6),0,dp(6));
            top.setTypeface(Typeface.DEFAULT_BOLD);top.setMaxLines(2);summary.setMaxLines(2);
            caption.addView(top);caption.addView(summary);caption.setFocusable(true);
            caption.setOnClickListener(v->{
                if(v.getTag() instanceof Tab tab)open(tab);
                else start((JSONObject)v.getTag());
            });
            caption.setOnLongClickListener(v->{more();return true;});
            expand(line,caption);line.addView(dots);
        }
        void more(){
            if(caption.getTag() instanceof Tab tab)sessionMenu(tab);
            else hostMenu((JSONObject)caption.getTag());
        }
        void bind(Object item){
            caption.setTag(item);dots.setTag(item);
            String name,detail;
            if(item instanceof Tab tab){
                name=tab.label();
                detail=badge(tab)+(tab.unread?"● ":"")+stateLabel(tab)+" · "+displayAddress(tab.host);
            }else{
                JSONObject h=(JSONObject)item;
                name=title(h);detail=displayAddress(h)+" · "+h.optString("mode");
            }
            top.setTextColor(item instanceof Tab tab&&"online".equals(tab.state)?palette.highlight:palette.ink);
            if(!name.contentEquals(top.getText())){
                top.setText(name);dots.setContentDescription(getString(R.string.actions_for,name));
            }
            if(!detail.contentEquals(summary.getText()))summary.setText(detail);
        }
    }
    private final class HomeRows extends BaseAdapter {
        final List<Object> items=new ArrayList<>();
        @Override public int getCount(){return items.size();}
        @Override public Object getItem(int i){return items.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public int getViewTypeCount(){return 3;}
        @Override public int getItemViewType(int i){
            return items.get(i) instanceof Integer id?(id==R.string.clear_search?2:1):0;
        }
        @Override public boolean areAllItemsEnabled(){return false;}
        @Override public boolean isEnabled(int i){return getItemViewType(i)!=1;}
        @Override public View getView(int i,View recycled,ViewGroup parent){
            if(items.get(i) instanceof Integer id){
                if(id==R.string.clear_search)
                    return recycled==null?button(getString(id),()->filter.setText("")):recycled;
                TextView label=recycled==null?text("",14,palette.mute):(TextView)recycled;
                label.setPadding(dp(8),dp(14),0,dp(2));label.setText(id);
                return label;
            }
            HomeCard card=recycled==null?new HomeCard():(HomeCard)recycled.getTag();
            card.bind(items.get(i));
            return card.line;
        }
    }
    private void render(){
        if(current!=null||listing==null)return;
        List<Object> items=listing.items;
        items.clear();
        String q=filter.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(Tab s:records){
            if(!q.isEmpty()&&!(s.label()+displayAddress(s.host)).toLowerCase(Locale.ROOT).contains(q))continue;
            if(items.isEmpty())items.add(R.string.sessions);
            items.add(s);
        }
        int sessions=items.size();
        for(JSONObject h:hosts){
            if(!q.isEmpty()&&!(title(h)+displayAddress(h)).toLowerCase(Locale.ROOT).contains(q))continue;
            if(items.size()==sessions)items.add(R.string.saved_hosts);
            items.add(h);
        }
        if(items.isEmpty())items.add(R.string.clear_search);
        listing.notifyDataSetChanged();
    }
    private final Handler reconnects=new Handler(Looper.getMainLooper());
    private ConnectivityManager connectivity;
    private boolean foreground,watching;
    private final ConnectivityManager.NetworkCallback networkEvents=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network network){scheduleWaiting();monitor.networkChanged();}
        @Override public void onLost(Network network){monitor.networkChanged();}
    };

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
        foreground=true;
        monitor.foreground(true);
        refreshTools();
        for(Tab tab:records)watchLabel(tab);
        updates.check(false);
        connectivity=getSystemService(ConnectivityManager.class);
        try{
            connectivity.registerDefaultNetworkCallback(networkEvents,reconnects);
            watching=true;
        }catch(RuntimeException unavailable){watching=false;}
        scheduleWaiting();
    }
    @Override protected void onStop(){
        closeDiscovery();
        if(clipboard!=null){clipboard.close();clipboard=null;}
        closePreview();
        foreground=false;
        monitor.foreground(false);
        for(Tab tab:records)stopLabels(tab);
        if(watching)connectivity.unregisterNetworkCallback(networkEvents);
        watching=false;
        for(Tab s:records)cancelTimer(s);
        super.onStop();
    }

    private boolean eligible(Tab s){
        return s.started && s.persistent() && s.host.optBoolean("auto",true)
                && credentials.has(s.host.optString("id"))
                && (!ROBOTOU.equals(s.mode)||RobotouServer.valid(s.remote));
    }
    private void cancelTimer(Tab s){
        if(s.timer!=null)reconnects.removeCallbacks(s.timer);
        s.timer=null;
    }
    private void scheduleWaiting(){
        if(foreground)for(Tab s:records)if(s.waiting())schedule(s);
    }
    private boolean hasNetwork(){
        // SSH hosts may be LAN-only. Internet validation is not required.
        return !watching || connectivity.getActiveNetwork()!=null;
    }
    private void schedule(Tab s){
        if(!foreground || !s.waiting() || s.timer!=null || !hasNetwork())return;
        s.timer=()->{
            s.timer=null;
            if(!foreground || !s.waiting() || !records.contains(s) || !hasNetwork())return;
            if(!eligible(s)){stopRetry(s);return;}
            s.attempts++;
            s.automatic=true;
            s.state="offline";
            if(s==current)open(s);
            else{
                s.buffer=createBuffer(s);
                activate(s);
            }
        };
        reconnects.postDelayed(s.timer,Math.min(30000,2000L<<s.attempts));
    }
    void stopRetry(Tab s){
        cancelTimer(s);
        if(s.automatic && s.active() && !s.waiting())
            action(json("action","detach","id",s.id));
        s.automatic=false;
        s.state="offline";
        if(current!=s)s.buffer=null;
        update();
    }
    private String badge(Tab s){
        if(!store.getBoolean("alerts",true))return "";
        return switch(s.signal){
            case ATTENTION -> "⚠ "+getString(R.string.attention)+" · ";
            case DONE -> "✓ "+getString(R.string.done)+" · ";
            case FAILED -> "✕ "+getString(R.string.failed)+" · ";
            case RUNNING -> "▶ ";
            default -> "";
        };
    }
    private void alertSettings(){
        String[] keys={"alerts","vibrate"};
        boolean[] flags={store.getBoolean(keys[0],true),store.getBoolean(keys[1],true)};
        new HandedDialog(this).setTitle(getString(R.string.activity_alerts))
            .setMultiChoiceItems(new String[]{getString(R.string.session_icons),getString(R.string.short_vibration)},flags,(d,i,on)->flags[i]=on)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(getString(R.string.save),(d,w)->{
                store.edit().putBoolean(keys[0],flags[0]).putBoolean(keys[1],flags[1]).apply();
                if(!flags[0])for(Tab tab:records)tab.signal=Signal.NONE;
                update();
            }).show();
    }
    private void signal(Tab tab,Signal next){
        if(next==tab.signal)return;
        tab.signal=next;
        update();
        long now=SystemClock.elapsedRealtime();
        if(next==Signal.NONE||next==Signal.RUNNING||now-lastBuzz<2000||!store.getBoolean("vibrate",true))return;
        lastBuzz=now;
        android.os.Vibrator vibrator=getSystemService(android.os.Vibrator.class);
        if(vibrator!=null&&vibrator.hasVibrator())
            vibrator.vibrate(android.os.VibrationEffect.createOneShot(70,android.os.VibrationEffect.DEFAULT_AMPLITUDE));
    }
    private void onConnectionState(Tab s,String value){
        stopLabels(s);
        boolean established="online".equals(s.state);
        s.state=value;
        if(established&&"finished".equals(value))signal(s,Signal.DONE);
        if(established&&"failed".equals(value))signal(s,Signal.FAILED);
        if("online".equals(value)){
            s.signal=Signal.NONE;s.signals=new TerminalSignals();
            s.comparison=null;
            s.since=SystemClock.elapsedRealtime();
            watchLabel(s);
            s.automatic=false;
        }else if(!s.active()){
            if(established && SystemClock.elapsedRealtime()-s.since>=30000)s.attempts=0;
            boolean transientLoss="listFailed".equals(value) || "offline".equals(value) || "noRoute".equals(value) || (s.automatic && "probeFailed".equals(value));
            if((established||s.automatic) && transientLoss && eligible(s)){
                s.state=s.attempts<5?"waiting":"exhausted";
                schedule(s);
            }
            s.automatic=false;
        }
    }
    private void stopPending(JSONObject h){
        for(Tab s:records)if(s.host==h&&(s.waiting()||s.automatic))stopRetry(s);
    }
    void clearCredentials(JSONObject h){
        credentials.remove(h.optString("id"));
        stopPending(h);
    }
    @Override protected void pinForgotten(String endpoint){
        for(JSONObject h:hosts)if(endpoint.equals(SshConnection.endpoint(h.optString("host"),h.optInt("port")))){
            routes.reset(h.optString("id"));
            h.remove("dial");
            for(Tab t:records)if(t.host==h)t.candidate=null;
            clearCredentials(h);
        }
        save();render();monitor.sync();
    }
    private void manageCredentials(JSONObject h){
        String kind=h.optBoolean("key")?getString(R.string.key_and_passphrase):getString(R.string.password_label);
        String profile=h.optString("id");
        boolean device=credentials.hasDeviceKey(profile);
        boolean saved=credentials.has(profile)||device;
        String note=saved?getString(R.string.credentials_clear_hint)
                :getString(R.string.credentials_empty);
        boolean enabled=credentials.usesDeviceKey(profile);
        if(device){
            kind=getString(R.string.device_key);
            note=(enabled?getString(R.string.device_key_active)+"\n"+credentials.fingerprint(profile)
                    :getString(R.string.device_key_inactive))
                    +"\n\n"+getString(R.string.device_key_clear_warning);
        }
        AlertDialog.Builder b=new HandedDialog(this).setTitle(kind+" · "+title(h))
            .setMessage(address(h)+"\n\n"+note).setNegativeButton(android.R.string.cancel,null);
        if(enabled)b.setNeutralButton(getString(R.string.original_login),(d,w)->{
            credentials.selectDeviceKey(profile,credentials.revision(profile),null);
            stopPending(h);render();
        });
        if(saved)b.setPositiveButton(getString(R.string.clear_credentials),(d,w)->{
            clearCredentials(h);toast(getString(R.string.credentials_cleared));render();
        });
        b.show();
    }
    @Override protected SshRoute routeFor(String profile,String target){return routes.create(profile,target);}
    private void policyChanged(JSONObject host){
        for(Tab t:records)if(host==null||t.host==host)t.comparison=null;
        monitor.policyChanged();
    }
    void confirmRoute(Tab tab,SshConnection before,String note){
        if(!tab.persistent()||!matches(tab,before))return;
        ask(getString(R.string.reconnect),note,()->{
            if(!matches(tab,before))return;
            stopLabels(tab);
            action(json("action","detach","id",tab.id));
            tab.state="offline";
            open(tab);
        });
    }
    void routeSettings(JSONObject h,Tab tab){
        String target=SshConnection.endpoint(h.optString("host"),h.optInt("port"));
        SshConnection before=tab==null?null:connection(tab.id);
        routes.show(h.optString("id"),target,()->{
            policyChanged(h);
            if(tab!=null)confirmRoute(tab,before,getString(R.string.route_reconnect));
        });
    }
    private void hostMenu(JSONObject h){
        int open=ROBOTOU.equals(h.optString("mode",ROBOTOU))?R.string.remote_sessions:R.string.new_session;
        menu(title(h),new String[]{getString(open),getString(R.string.edit_host),getString(R.string.relocate),getString(R.string.discover_hosts),
                getString(R.string.credentials),getString(R.string.ssh_routes),getString(R.string.forget_action),getString(R.string.delete_host)},
            ()->start(h),()->edit(h),()->relocate(h),()->discover(h),()->manageCredentials(h),()->routeSettings(h,null),
            ()->action(json("action","forget","host",h.optString("host"),"port",h.optInt("port"))),()->removeHost(h));
    }
    static String dialHost(JSONObject host){return host.optString("dial",host.optString("host"));}
    private void closeDiscovery(){
        if(discovery!=null){discovery.close();discovery=null;}
    }
    private void discover(JSONObject target){
        closeDiscovery();
        if(target!=null&&!hasPin(target)){toast(getString(R.string.pin_first));return;}
        discovery=new LanDiscovery(this,target==null?0:target.optInt("port"),
                host->pickedHost(target,host),
                ()->{if(target==null)edit(null);else relocate(target);},
                ()->discover(target));
        discovery.show();
    }
    private void pickedHost(JSONObject target,LanDiscovery.Host host){
        if(target!=null){
            if(hosts.contains(target)&&target.optInt("port")==host.port())relocate(target,host.ip());
            return;
        }
        List<JSONObject> matches=new ArrayList<>();
        for(JSONObject h:hosts)if(h.optInt("port")==host.port()&&hasPin(h))matches.add(h);
        if(matches.isEmpty()){edit(null,host);return;}
        String[] options=new String[matches.size()+1];
        options[0]=getString(R.string.add_host_action);
        for(int i=0;i<matches.size();i++){
            JSONObject h=matches.get(i);
            options[i+1]=getString(R.string.relocate)+" · "+title(h)+"\n"+address(h);
        }
        new HandedDialog(this).setTitle(host.toString()).setNegativeButton(android.R.string.cancel,null)
                .setItems(options,(dialog,index)->{
                    if(index==0)edit(null,host);
                    else pickedHost(matches.get(index-1),host);
                }).show();
    }
    private void relocate(JSONObject h){relocate(h,dialHost(h));}
    private void relocate(JSONObject h,String suggested){
        if(!hasPin(h)){toast(getString(R.string.pin_first));return;}
        prompt(getString(R.string.relocate_note,address(h)),getString(R.string.host_address),suggested,value->{
            String candidate=value.trim();
            try{SshConnection.endpoint(candidate,h.optInt("port"));}
            catch(IllegalArgumentException bad){return false;}
            if(!hosts.contains(h)||!hasPin(h))return false;
            if(records.stream().anyMatch(t->t.host==h && t.candidate!=null && t.active())){
                toast(getString(R.string.wait_for_connection));return true;
            }
            start(h,h.optString("mode",ROBOTOU),candidate);
            return true;
        });
    }
    @Override protected boolean canChooseSession(String id){
        return current!=null && current.id.equals(id);
    }
    @Override protected void dialVerified(String id,String dial){
        Tab tab=find(id);
        if(tab==null||!dial.equals(tab.candidate)||!hosts.contains(tab.host))return;
        JSONObject h=tab.host;
        tab.candidate=null;
        if(dial.equalsIgnoreCase(h.optString("host")))h.remove("dial");
        else try{h.put("dial",dial);}catch(JSONException impossible){throw new AssertionError(impossible);}
        routes.reset(h.optString("id"));
        save();policyChanged(h);render();
    }
    private void removeHost(JSONObject h){
        if(records.stream().anyMatch(s->s.host==h)){toast(getString(R.string.remove_sessions_first));return;}
        ask(getString(R.string.delete_host),address(h),()->{clearCredentials(h);routes.forget(h.optString("id"));hosts.remove(h);save();home();});
    }
    Spinner choices(String[] labels,int selected){
        Spinner s=new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));
        s.setMinimumHeight(dp(48));s.setSelection(selected);return s;
    }
    void edit(JSONObject previous){edit(previous,null);}
    private void edit(JSONObject previous,LanDiscovery.Host discovered){
        JSONObject h=previous!=null?previous:discovered==null?json("id",id(),"port",22):
                json("id",id(),"port",discovered.port(),"host",discovered.ip());
        ScrollView scroll=new ScrollView(this);LinearLayout body=box(false);scroll.addView(body);
        body.setPadding(dp(18),dp(8),dp(18),dp(8));
        EditText host=input(getString(R.string.host_address),h.optString("host"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText user=input(getString(R.string.username),h.optString("user"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText port=input(getString(R.string.port),h.optString("port"),InputType.TYPE_CLASS_NUMBER);
        EditText name=input(getString(R.string.optional_name),h.optString("name"),InputType.TYPE_CLASS_TEXT);
        String[] modes={ROBOTOU,"tmux","plain"};
        Spinner auth=choices(new String[]{getString(R.string.password_label),getString(R.string.private_key_file)},h.optBoolean("key")?1:0);
        Spinner mode=choices(new String[]{getString(R.string.mode_robotou),getString(R.string.mode_tmux),getString(R.string.mode_ssh)},Math.max(0,Arrays.asList(modes).indexOf(h.optString("mode"))));
        body.addView(host);body.addView(user);body.addView(port);body.addView(name);
        body.addView(text(getString(R.string.authentication),13,palette.mute));body.addView(auth);
        body.addView(text(getString(R.string.terminal_mode),13,palette.mute));body.addView(mode);
        CheckBox install=new CheckBox(this);
        install.setText(R.string.auto_install);
        install.setChecked(mode.getSelectedItemPosition()==0 && h.optBoolean("autoInstall",true));
        body.addView(install);
        install.setOnCheckedChangeListener((b,checked)->{
            if(checked)mode.setSelection(0);
        });
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
                if(position!=0)install.setChecked(false);
            }
            public void onNothingSelected(AdapterView<?> parent){}
        });
        CheckBox auto=new CheckBox(this);
        auto.setText(getString(R.string.auto_resume));
        auto.setChecked(h.optBoolean("auto",true));
        body.addView(auto);
        int[] seconds={15,30,60,0};
        int choice=0;
        for(int i=0;i<seconds.length;i++)if(seconds[i]==h.optInt("keepAlive",15))choice=i;
        Spinner interval=choices(new String[]{"15 s","30 s","60 s",getString(R.string.off)},choice);
        body.addView(text(getString(R.string.keepalive_hint),13,palette.mute));
        body.addView(interval);
        if(credentials.usesDeviceKey(h.optString("id")))
            body.addView(text(getString(R.string.device_key_priority),13,palette.mute));
        if(credentials.has(h.optString("id"))||credentials.hasDeviceKey(h.optString("id")))
            body.addView(text(getString(R.string.clear_on_change),13,palette.mute));
        AlertDialog d=new HandedDialog(this).setTitle(previous==null?getString(R.string.add_host):getString(R.string.edit_host))
            .setView(scroll).setNegativeButton(android.R.string.cancel,null).setPositiveButton(getString(R.string.save),null).create();
        d.show();
        Button commit=d.getButton(AlertDialog.BUTTON_POSITIVE);
        commit.setOnClickListener(v->{
            if(!d.isShowing())return;
            String endpoint=host.getText().toString().trim(),login=user.getText().toString().trim();
            String message=getString(R.string.invalid_value);
            try{SshConnection.endpoint(endpoint,22);}catch(IllegalArgumentException ex){host.setError(message);host.requestFocus();return;}
            if(login.isEmpty()||login.length()>128||login.matches(".*\\p{Cntrl}.*")){user.setError(message);user.requestFocus();return;}
            int p;
            try{p=Integer.parseInt(port.getText().toString());SshConnection.endpoint(endpoint,p);}
            catch(IllegalArgumentException ex){port.setError("1–65535");port.requestFocus();return;}
            if(records.stream().anyMatch(s->s.host==h)&&(!h.optString("host").equals(endpoint)||!h.optString("user").equals(login)||h.optInt("port")!=p)){
                host.setError(getString(R.string.separate_host));host.requestFocus();return;
            }
            JSONObject next=json("host",endpoint,"user",login,"port",p,"name",name.getText().toString().trim(),
                    "autoInstall",mode.getSelectedItemPosition()==0 && install.isChecked(),
                    "keepAlive",seconds[interval.getSelectedItemPosition()],"auto",auto.isChecked(),"mode",modes[mode.getSelectedItemPosition()],"key",auth.getSelectedItemPosition()==1);
            if(previous!=null && (!address(h).equals(address(next)) || h.optBoolean("key")!=next.optBoolean("key"))){
                routes.reset(h.optString("id"));
                h.remove("dial");
                clearCredentials(h);
            }
            if(!auto.isChecked())stopPending(h);
            try{for(Iterator<String> it=next.keys();it.hasNext();){String key=it.next();h.put(key,next.get(key));}}
            catch(JSONException bad){throw new IllegalArgumentException(bad);}
            if(previous==null)hosts.add(0,h);
            for(Tab tab:records)if(tab.host==h && connection(tab.id)!=null)
                connection(tab.id).keepAlive(h.optInt("keepAlive",15));
            commit.setEnabled(false);save();d.dismiss();home();
        });
        d.setOnKeyListener((dialog,code,e)->{
            if(e.isCtrlPressed()&&code==KeyEvent.KEYCODE_S){if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)commit.performClick();return true;}
            if(code==KeyEvent.KEYCODE_ESCAPE){d.cancel();return true;}return false;
        });
        host.requestFocus();
    }

    private String stateLabel(Tab s){
        return switch(s.state){
            case "ending" -> getString(R.string.ending_session);
            case "waiting" -> getString(R.string.waiting_resume,(s.attempts+1)+"/5");
            case "exhausted" -> getString(R.string.retries_stopped);
            case "unlock" -> getString(R.string.login_again);
            case "online" -> getString(R.string.connected);
            case "connecting","opening" -> getString(R.string.connecting);
            case "installing" -> getString(R.string.installing_robotou);
            case "missing" -> getString(R.string.session_missing);
            case "cancelled" -> getString(R.string.cancelled);
            case "changed" -> getString(R.string.host_key_changed);
            case "untrusted" -> getString(R.string.untrusted);
            case "authFailed" -> getString(R.string.auth_failed);
            case "invalidKey" -> getString(R.string.bad_key);
            case "noRoute" -> getString(R.string.no_route);
            case "noTmux" -> getString(R.string.tmux_unavailable);
            case "algorithm" -> getString(R.string.algorithm_error);
            case "installFailed" -> getString(R.string.install_failed);
            case "probeFailed","unsupported" -> getString(R.string.setup_unavailable);
            case "badList" -> getString(R.string.bad_list);
            case "listFailed" -> getString(R.string.list_failed);
            case "busy" -> getString(R.string.limit_reached);
            default -> s.started&&s.persistent()?getString(R.string.resume):getString(R.string.disconnected);
        };
    }
    void start(JSONObject h){
        start(h,h.optString("mode",ROBOTOU));
    }
    private void start(JSONObject h,String mode){start(h,mode,null);}
    private void start(JSONObject h,String mode,String candidate){
        if(records.stream().filter(Tab::active).count()>=8){toast(getString(R.string.connection_limit));return;}
        Tab s=new Tab(h,id(),mode);s.candidate=candidate;records.add(0,s);open(s);
    }
    private TerminalPane.Buffer createBuffer(Tab s){
        return new TerminalPane.Buffer(new TerminalPane.Listener(){
            public void write(byte[] bytes){if(s.state.equals("online"))sendBytes(s.id,bytes);}
            public void resize(int cols,int rows){
                if(s.active())action(json("action","size","id",s.id,"cols",cols,"rows",rows));
            }
            public void copy(){if(current==s)copyText(s);}
            public void paste(){if(current==s)requestPaste(s);}
            public void submit(String line){
                if(s.signals.command(line))signal(s,Signal.RUNNING);
            }
            public void choice(String line,String key){
                SshConnection ssh=connection(s.id);
                if(!matches(s,ssh))return;
                long serial=s.outputSerial;
                String caption=getString(R.string.send_key,key);
                ask(caption,address(s.host)+"\n\n"+line.trim()+"\n\n"+
                    getString(R.string.choice_warning),()->{
                    if(serial!=s.outputSerial||!matches(s,ssh)){
                        toast(getString(R.string.terminal_changed));return;
                    }
                    pane.clearModifiers();pane.type(key);
                });
            }
            public void bell(){signal(s,Signal.ATTENTION);}
            public void interaction(){
                if(current==s)ScreenAwake.interaction(NativeActivity.this);
                if(s.signal!=Signal.RUNNING)signal(s,Signal.NONE);
            }
            public void modifiersConsumed(){if(current==s)refreshModifiers();}
        });
    }
    private void closePreview(){
        if(preview!=null)preview.close();
        preview=null;
    }
    void previewClosed(ContentPreview page){if(preview==page)preview=null;}
    void copyPreview(String target){action(json("action","copy","data",target));}
    void showPreview(Tab s,String target){
        SshConnection ssh=connection(s.id);
        if(ssh==null||!matches(s,ssh)){toast(getString(R.string.connect_first));return;}
        closePreview();
        preview=new ContentPreview(this,s,target,ssh);
        preview.show();
    }
    private void findText(){
        if(current==null||current.buffer==null||pane==null)return;
        String selected=pane.selectedText();
        String seed=selected!=null&&selected.length()<=256&&!selected.contains("\n")?selected:"";
        pane.clearSelection();
        new TerminalFind(this,current.buffer.text(),seed,
                value->action(json("action","copy","data",value,"selection",true)));
    }
    private void copyText(Tab s){
        if(s.buffer==null)return;
        String selected=pane.selectedText();
        if(selected!=null){
            if(selected.length()>65536){toast(getString(R.string.smaller_range));return;}
            if(!selected.isEmpty())action(json("action","copy","data",selected,"selection",true));
            pane.clearSelection();
            return;
        }
        TextView view=text(s.buffer.text(),14,palette.ink);
        view.setMaxLines(Integer.MAX_VALUE);view.setEllipsize(null);view.setTextIsSelectable(true);view.setTypeface(Typeface.MONOSPACE);
        ScrollView scroll=new ScrollView(this);scroll.addView(view);
        new HandedDialog(this).setTitle(getString(R.string.select_text)).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(getString(R.string.copy_all),(d,w)->{
                String data=view.getText().toString();
                if(data.length()>65536){toast(getString(R.string.smaller_range));return;}
                action(json("action","copy","data",data));
            }).show();
    }
    private void requestPaste(Tab s){
        if(!s.state.equals("online"))return;
        android.content.ClipData clip=getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
            android.net.Uri uri=clip.getItemAt(i).getUri();
            if(uri!=null && "content".equals(uri.getScheme())){files(s,uri);return;}
        }
        action(json("action","paste","id",s.id,"label",address(s.host)));
    }
    private void activate(Tab s){
        if(s.active())return;
        if(!s.automatic)s.attempts=0;
        s.resuming=s.started&&s.persistent();
        s.state="connecting";update();
        action(json("action","open","id",s.id,"profile",s.host.optString("id"),"automatic",s.automatic,"host",s.host.optString("host"),"port",s.host.optInt("port"),
                "user",s.host.optString("user"),"key",s.host.optBoolean("key"),"mode",s.mode,"remote",s.remote,
                "keepAlive",s.host.optInt("keepAlive",15),"autoInstall",s.host.optBoolean("autoInstall",true),
                "dial",s.candidate==null?s.host.optString("dial"):s.candidate,
                "verifyOnly",s.candidate!=null&&!ROBOTOU.equals(s.mode),
                "resume",s.resuming,"cols",s.buffer.cols(),"rows",s.buffer.rows()));
    }
    void open(Tab s){
        if(s.ending!=null){toast(stateLabel(s));return;}
        if(current==s&&s.active())return;
        if(split!=null&&split.contains(s)&&"online".equals(s.state)){
            focusSplit(s,split.view(s));return;
        }
        renderSession(s,true);
    }
    private void renderSession(Tab s,boolean connect){
        toolbox=null;
        if(current!=null&&current!=s)leave();
        else retirePane();
        s.unread=false;
        root.removeAllViews();
        listing=null;filter=null;current=s;
        LinearLayout page=box(false),bar=controls(),info=box(false);
        LinearLayout workspace=controls();
        sidebar=box(false);sidebar.setBackgroundColor(palette.card);
        LinearLayout sections=controls();
        sessionTab=button(getString(R.string.tabs),()->selectSide(false));
        fileTab=button(getString(R.string.files),()->selectSide(true));
        expand(sections,sessionTab);expand(sections,fileTab);
        sidebar.addView(sections);
        sideContent=box(false);expand(sidebar,sideContent);
        workspace.addView(sidebar,dp(224),MATCH_PARENT);
        workspace.addView(page,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        sideToggle=button("☰",()->{sideHidden=!sideHidden;updateSide();});
        sideToggle.setContentDescription(getString(R.string.tabs)+" / "+getString(R.string.remote_files));
        bar.addView(sideToggle);
        Button back=button("‹",this::home);back.setContentDescription(getString(R.string.hosts));back.setTextSize(28);bar.addView(back);
        heading=text(s.label(),16,palette.ink);heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.MIDDLE);info.addView(heading);
        heading.setOnClickListener(v->rename(current));
        info.setOnLongClickListener(v->{hostInfo(current);return true;});
        status=text("",12,palette.mute);status.setSingleLine();info.addView(status);
        // Keep the folder beside the title, including when the outer header is mirrored.
        LinearLayout title=box(true);
        expand(title,info);
        folder=iconKey(getString(R.string.remote_files),R.drawable.session_folder,()->files(current,null));
        title.addView(folder,dp(48),dp(48));
        expand(bar,title);
        status.setOnClickListener(v->hostInfo(current));
        heading.setOnLongClickListener(v->{hostInfo(current);return true;});
        splitToggle=button("◫",this::toggleSplit);
        splitToggle.setTextSize(23);bar.addView(splitToggle);
        tabsButton=button(getString(R.string.tabs),this::switcher);
        tabsButton.setSingleLine();
        tabsButton.setMaxWidth(dp(88));
        tabsButton.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        bar.addView(tabsButton);bar.addView(button("•••",()->sessionMenu(current)));page.addView(bar);
        TextView metrics=text("",13,palette.highlight);
        metrics.setSingleLine();metrics.setVisibility(View.GONE);
        metrics.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        metrics.setOnClickListener(v->hostInfo(current));
        page.addView(metrics,MATCH_PARENT,dp(28));monitor.attach(metrics);
        if((connect&&!s.active())||s.buffer==null)s.buffer=createBuffer(s);
        pane=new TerminalPane(this,s.buffer);
        pane.setContentDescription(getString(R.string.remote_terminal));
        expand(page,pane);
        LinearLayout recovery=controls();
        retry=button(getString(R.string.reconnect),()->{if(current.waiting()||current.automatic)stopRetry(current);else open(current);});
        newSession=button(getString(R.string.new_session),()->{
            if(current.canStartNew())start(current.host,current.mode);
        });
        expand(recovery,retry);expand(recovery,newSession);page.addView(recovery);
        keyboard=box(false);
        // Allow a full down stroke from the lower chevron before reaching Android navigation.
        keyboard.setPadding(0,0,0,dp(DirectionPad.BOTTOM_SPACE_DP));
        page.addView(keyboard);addKeyboard(keyboard,s);
        root.addView(workspace);
        updateSide();
        if(connect&&!s.active())activate(s);else update();
        pane.requestFocus();
    }
    private boolean canSplit(){
        var config=getResources().getConfiguration();
        return config.smallestScreenWidthDp>=600&&config.screenWidthDp>=600;
    }
    private void toggleSplit(){
        if(split!=null){renderSession(current,false);return;}
        Tab first=current;
        List<Tab> targets=new ArrayList<>();
        for(Tab tab:records)if(tab!=first&&"online".equals(tab.state)&&tab.buffer!=null)targets.add(tab);
        if(targets.isEmpty()){toast(getString(R.string.split_need_two));return;}
        String[] names=new String[targets.size()];
        for(int i=0;i<targets.size();i++){
            Tab tab=targets.get(i);
            names[i]=tab.label()+"\n"+address(tab.host);
        }
        new HandedDialog(this).setTitle(R.string.split_open).setItems(names,(d,i)->{
            if(current==first)startSplit(targets.get(i));
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void startSplit(Tab other){
        if(!canSplit()||split!=null||current==other||!records.contains(other)||other.buffer==null
                ||!"online".equals(other.state)||!"online".equals(current.state))return;
        LinearLayout page=(LinearLayout)pane.getParent();
        int position=page.indexOfChild(pane);
        pane.releaseInput();
        page.removeView(pane);
        other.unread=false;
        split=new SplitTerminals(this,other);
        page.addView(split,position,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        pane.requestFocus();
        update();
    }
    void focusSplit(Tab tab,TerminalPane view){
        if(split==null||!split.contains(tab)||tab==current||!"online".equals(tab.state))return;
        closePreview();
        pane.releaseInput();
        current=tab;pane=view;tab.unread=false;
        keyboard.removeAllViews();
        addKeyboard(keyboard,tab);
        update();
        view.requestFocus();
    }
    private void collapseSplit(){
        Tab other=split.other();
        renderSession("online".equals(current.state)||!"online".equals(other.state)?current:other,false);
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(root!=null&&!getResources().getConfiguration().getLocales().equals(shownLocales))refreshAppearance();
        updateOrientation();
        refreshTools();
        if(split!=null&&!canSplit())collapseSplit();
        else updateSide();
    }
    private void clearSide(){
        sideRows=null;
        if(tree!=null){tree.close();tree=null;}
        if(sideContent!=null)sideContent.removeAllViews();
    }
    private void selectSide(boolean files){
        showFiles=files;
        updateSide();
        pane.requestFocus();
    }
    private void updateSide(){
        if(sidebar==null)return;
        splitToggle.setVisibility(canSplit()&&"online".equals(current.state)?View.VISIBLE:View.GONE);
        splitToggle.setText(split==null?"◫":"×");
        splitToggle.setContentDescription(getString(split==null?R.string.split_open:R.string.split_close));
        boolean tablet=canSplit()&&split==null;
        sideToggle.setVisibility(tablet?View.VISIBLE:View.GONE);
        sidebar.setVisibility(tablet&&!sideHidden?View.VISIBLE:View.GONE);
        if(!tablet||sideHidden){clearSide();return;}
        sessionTab.setTextColor(showFiles?palette.mute:palette.highlight);fileTab.setTextColor(showFiles?palette.highlight:palette.mute);
        sessionTab.setSelected(!showFiles);fileTab.setSelected(showFiles);
        if(showFiles){
            SshConnection ssh=connection(current.id);
            if(tree!=null&&tree.active(ssh))return;
            clearSide();
            if(matches(current,ssh))tree=new RemoteTree(this,current,ssh,sideContent);
            else sideContent.addView(text(getString(R.string.connect_first),14,palette.mute));
            return;
        }
        if(sideRows==null){
            clearSide();
            ListView list=new ListView(this);
            list.setDivider(null);list.setItemsCanFocus(true);
            sideRows=new SideRows();list.setAdapter(sideRows);expand(sideContent,list);
        }
        sideRows.items.clear();sideRows.items.addAll(records);
        sideRows.notifyDataSetChanged();
    }
    private final class SideRows extends BaseAdapter {
        final List<Tab> items=new ArrayList<>();
        @Override public int getCount(){return items.size();}
        @Override public Tab getItem(int i){return items.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int i,View recycled,ViewGroup parent){
            Tab tab=items.get(i);
            TextView label=(TextView)recycled;
            if(label==null){
                label=text("",14,palette.ink);
                label.setMaxLines(2);label.setMinHeight(dp(52));label.setGravity(Gravity.CENTER_VERTICAL);
                label.setFocusable(true);
                label.setOnClickListener(v->open((Tab)v.getTag()));
                label.setOnLongClickListener(v->{sessionMenu((Tab)v.getTag());return true;});
            }
            String symbol=tab==current?"✓ ":tab.unread?"● ":"";
            String value=symbol+badge(tab)+tab.label()+"\n"+stateLabel(tab)+" · "+address(tab.host);
            if(!value.contentEquals(label.getText()))label.setText(value);
            label.setTag(tab);label.setTextColor(tab==current?palette.highlight:palette.ink);
            if(label.isSelected()!=(tab==current)){
                label.setSelected(tab==current);
                label.setBackground(tab==current?fill(palette.bg):null);
            }
            return label;
        }
    }
    private Button character(String value){
        Button b=button(value,()->pane.type(value));
        b.setPadding(0,0,0,0);
        b.setSingleLine();
        printable.put(b,value);
        return b;
    }
    private void refreshModifiers(){
        ctrl.setSelected(pane.ctrl());shift.setSelected(pane.shift());
        alt.setSelected(pane.alt());alt.setTextColor(pane.alt()?palette.highlight:palette.accent);
        ctrl.setTextColor(pane.ctrl()?palette.highlight:palette.accent);
        shift.setTextColor(pane.shift()?palette.highlight:palette.accent);
        for(Map.Entry<Button,String> item:printable.entrySet()){
            String value=item.getValue();
            item.getKey().setText(pane.shift()?TerminalPane.shifted(value):value);
        }
    }
    private HorizontalScrollView strip(LinearLayout content){
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }
    private ImageButton iconKey(String name,int icon,Runnable click){
        ImageButton key=new ImageButton(this,null,android.R.attr.borderlessButtonStyle);
        key.setOnClickListener(v->click.run());
        key.setContentDescription(name);
        key.setTooltipText(name);
        key.setImageResource(icon);
        key.setScaleType(ImageView.ScaleType.CENTER);
        key.setImageTintList(ColorStateList.valueOf(palette.accent));
        return key;
    }
    private void shortcut(LinearLayout group,View key){
        if(key instanceof Button label){
            label.setSingleLine();
            label.setMinWidth(0);
            label.setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        key.setMinimumWidth(0);
        key.setPadding(dp(1),0,dp(1),0);
        group.addView(key,dp(38),dp(48));
    }
    private void keyWidth(View key,int width){
        ViewGroup.LayoutParams lp=key.getLayoutParams();
        if(lp.width!=width){lp.width=width;key.setLayoutParams(lp);}
    }
    // DirectionPad routes taps through Button.performClick(), also used by accessibility.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void addKeyboard(LinearLayout page,Tab s){
        printable.clear();
        LinearLayout top=controls(),digits=box(true),row=controls(),modifiers=box(true),keys=box(true);
        top.setBackgroundColor(palette.card);
        LinearLayout start=box(true),end=box(true);
        shortcut(start,button("Esc",()->pane.key(KeyEvent.KEYCODE_ESCAPE,0)));
        shortcut(start,button("Home",()->pane.key(KeyEvent.KEYCODE_MOVE_HOME,0)));
        shortcut(end,button("End",()->pane.key(KeyEvent.KEYCODE_MOVE_END,0)));
        shortcut(end,iconKey("Enter",R.drawable.key_enter,()->pane.key(KeyEvent.KEYCODE_ENTER,0)));
        top.addView(start);
        for(String digit:KeyOrder.load(store,true)){
            Button b=character(digit);
            b.setTextColor(palette.ink);
            shortcut(digits,b);
        }
        digits.setGravity(Gravity.CENTER);
        expand(top,strip(digits));top.addView(end);page.addView(top);

        Button tab=button("Tab",()->pane.key(KeyEvent.KEYCODE_TAB,0));
        ctrl=button("Ctrl",()->{pane.toggleCtrl();refreshModifiers();});
        shift=button("Shift",()->{pane.toggleShift();refreshModifiers();});
        alt=button("Alt",()->{pane.toggleAlt();refreshModifiers();});
        for(View b:new View[]{tab,ctrl,shift,alt})shortcut(modifiers,b);
        // Equal viewport weights keep the pad centered regardless of key order or locale.
        expand(row,strip(modifiers));
        String hint=getString(R.string.pad_hint);
        Button pad=button("",()->DirectionPad.show(this,code->{if(current==s)pane.key(code,0);}));
        pad.setContentDescription(hint);pad.setBackground(new DirectionIcon());
        pad.setOnTouchListener(new DirectionPad(this,code->{if(current==s)pane.key(code,0);}));
        row.addView(pad,dp(38),dp(48));
        for(String key:KeyOrder.load(store,false)){
            Button b=switch(key){
                case "PgUp" -> button(key,()->pane.key(KeyEvent.KEYCODE_PAGE_UP,0));
                case "PgDn" -> button(key,()->pane.key(KeyEvent.KEYCODE_PAGE_DOWN,0));
                case "^C" -> button(key,()->pane.type("\003"));
                case "Paste" -> button(KeyOrder.label(this,key),()->{pane.clearModifiers();requestPaste(s);});
                case "Copy" -> button(KeyOrder.label(this,key),()->{pane.clearModifiers();copyText(s);});
                case "Password" -> button(KeyOrder.label(this,key),()->terminalPassword(s));
                default -> character(key);
            };
            shortcut(keys,b);
        }
        expand(row,strip(keys));page.addView(row);

        // An odd number of cells centers the pad and keeps the two rows aligned.
        LinearLayout[] groups={start,digits,end,modifiers,keys};
        top.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=r-l;
            if(width<=0)return;
            int columns=Math.max(7,(width/dp(38))|1);
            int cell=width/columns;
            for(LinearLayout group:groups)
                for(int i=0;i<group.getChildCount();i++)keyWidth(group.getChildAt(i),cell);
            keyWidth(pad,cell);
        });
        refreshModifiers();
    }
    private void switcher(){
        List<Tab> list=new ArrayList<>(records);
        String[] labels=new String[list.size()+2];
        labels[0]=getString(R.string.new_connection);
        labels[1]=getString(R.string.host_list);
        for(int i=0;i<list.size();i++){
            Tab s=list.get(i);
            SshConnection ssh=connection(s.id);
            String path=ssh!=null&&ssh.route!=null&&"online".equals(s.state)?" · "+routes.current(ssh):"";
            labels[i+2]=badge(s)+(s==current?"✓ ":s.unread?"● ":"")+s.label()+" · "+stateLabel(s)+"\n"+address(s.host)+path;
        }
        new HandedDialog(this).setTitle(R.string.connection_center)
                .setNeutralButton(R.string.host_info,(d,w)->{if(current!=null)hostInfo(current);})
                .setItems(labels,(d,i)->{
            if(i==0){
                String[] names=new String[hosts.size()+1];
                names[0]=getString(R.string.add_host_action);
                for(int j=0;j<hosts.size();j++)names[j+1]=title(hosts.get(j))+"\n"+address(hosts.get(j));
                new HandedDialog(this).setItems(names,(x,j)->{if(j==0)edit(null);else start(hosts.get(j-1));}).show();
            }else if(i==1)home();
            else open(list.get(i-2));
        }).show();
    }
    void prompt(String label,String hint,String initial,java.util.function.Predicate<String> submit){
        EditText field=input(hint,initial,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog d=new HandedDialog(this).setTitle(label).setView(field)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(getString(R.string.save),null).show();
        Button ok=d.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setOnClickListener(v->{
            if(!d.isShowing())return;
            if(submit.test(field.getText().toString())){ok.setEnabled(false);d.dismiss();}
            else{field.setError(getString(R.string.invalid_name));field.requestFocus();}
        });
        d.setOnKeyListener((dialog,code,event)->{
            if(code==KeyEvent.KEYCODE_ESCAPE){d.cancel();return true;}
            if(!event.isCtrlPressed()||code!=KeyEvent.KEYCODE_S)return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)ok.performClick();
            return true;
        });
        field.requestFocus();field.selectAll();
    }
    @Override protected String localSessionName(String id,String remote){
        Tab tab=find(id);
        return tab==null?null:savedName(records,tab,remote);
    }
    static String savedName(List<Tab> records,Tab tab,String remote){
        String cached=null;
        for(Tab other:records){
            if(other.host!=tab.host||!ROBOTOU.equals(other.mode)||!other.remote.equals(remote))continue;
            if("online".equals(other.state))return other.alias;
            if(!other.alias.isEmpty())cached=other.alias;
        }
        return cached;
    }
    // Old local-only aliases stay available until removed explicitly. A failed
    // query, a cancelled picker or another SSH account can never retire a record.
    static void retireVerified(List<Tab> records,Tab selected,List<RobotouServer.Entry> entries){
        Map<String,String> shared=new HashMap<>();
        for(RobotouServer.Entry e:entries)shared.put(e.name,e.alias);
        for(Tab tab:records){
            if(tab.host!=selected.host||tab.legacy==null||!shared.containsKey(tab.remote))continue;
            String alias=tab.legacy.optString("alias");
            if(alias.isEmpty()||alias.equals(shared.get(tab.remote)))tab.legacy=null;
        }
    }
    @Override protected void sessionsVerified(String id,List<RobotouServer.Entry> entries){
        Tab selected=find(id);
        if(selected==null)return;
        retireVerified(records,selected,entries);
        records.removeIf(other->other!=selected&&other!=current&&!other.active()&&other.host==selected.host
                &&ROBOTOU.equals(other.mode)&&other.legacy==null&&selected.remote.equals(other.remote));
        save();
    }
    @Override protected void sessionSelected(String id,String remote,String alias){
        Tab tab=find(id);
        if(tab!=null&&alias!=null)tab.alias=alias;
        super.sessionSelected(id,remote,alias);
    }
    private void setSharedName(Tab tab,String name){
        for(Tab other:records)if(other.host==tab.host&&ROBOTOU.equals(other.mode)&&other.remote.equals(tab.remote))
            other.alias=name;
        save();update();
    }
    private void stopLabels(Tab s){
        if(s.labels!=null)s.labels.stop();
        s.labels=null;
    }
    private void watchLabel(Tab s){
        if(!foreground||s.labels!=null||s.savingLabel||!records.contains(s)||!"online".equals(s.state)
                ||!ROBOTOU.equals(s.mode)||!RobotouServer.valid(s.remote))return;
        SshConnection ssh=connection(s.id);
        if(ssh==null||!trusted(ssh))return;
        SessionLabels watch=new SessionLabels();
        s.labels=watch;
        watch.watch(ssh.onlineSession(),s.remote,name->runOnUiThread(()->{
            if(s.labels==watch&&connection(s.id)==ssh&&trusted(ssh)&&!name.equals(s.alias)){
                setSharedName(s,name);
            }
        }),()->runOnUiThread(()->{
            if(s.labels!=watch)return;
            s.labels=null;
            reconnects.postDelayed(()->watchLabel(s),30000);
        }));
    }
    private void rename(Tab s){
        boolean shared=ROBOTOU.equals(s.mode)&&"online".equals(s.state)&&RobotouServer.valid(s.remote);
        SshConnection ssh=connection(s.id);
        String remote=s.remote;
        prompt(getString(shared?R.string.shared_name:R.string.local_name),getString(R.string.name_default),s.alias,value->{
            if(!SessionLabels.valid(value))return false;
            String name=value.trim();
            if(!records.contains(s)||s.savingLabel||!s.remote.equals(remote)||ssh!=connection(s.id)){
                toast(getString(R.string.session_changed));return true;
            }
            if(!shared){
                s.alias=name;
                if(s.legacy!=null)try{s.legacy.put("alias",name);}catch(JSONException impossible){throw new AssertionError(impossible);}
                save();update();return true;
            }
            if(ssh==null||!trusted(ssh)){toast(getString(R.string.session_changed));return true;}
            stopLabels(s);
            s.savingLabel=true;
            new Thread(()->{
                boolean saved;
                try{SessionLabels.write(ssh.onlineSession(),remote,name);saved=true;}
                catch(Exception error){saved=false;}
                boolean success=saved;
                runOnUiThread(()->{
                    s.savingLabel=false;
                    if(isDestroyed()||!records.contains(s))return;
                    if(success&&remote.equals(s.remote)&&connection(s.id)==ssh){
                        setSharedName(s,name);
                    }else toast(getString(R.string.label_failed));
                    watchLabel(s);
                });
            },"save-session-label").start();
            return true;
        });
    }
    boolean matches(Tab s,SshConnection ssh){
        return !isFinishing()&&!isDestroyed()&&current==s&&"online".equals(s.state)&&connection(s.id)==ssh&&trusted(ssh);
    }
    static boolean experiments(android.content.Context context){
        return BuildConfig.HAS_EXPERIMENTS&&context.getSharedPreferences("library",MODE_PRIVATE)
                .getBoolean("experimentalTools",false);
    }
    private void about(){
        Button version=button(BuildConfig.VERSION_NAME,()->{});
        AlertDialog dialog=new HandedDialog(this).setTitle(getString(R.string.about_app)+" · robotou")
                .setView(version).setPositiveButton(android.R.string.ok,null).create();
        if(BuildConfig.HAS_EXPERIMENTS){
            version.setOnClickListener(new View.OnClickListener(){
                int taps;
                long last;
                @Override public void onClick(View v){
                    long now=SystemClock.elapsedRealtime();
                    if(now-last>1500)taps=0;
                    last=now;
                    if(++taps!=7)return;
                    boolean enabled=!experiments(NativeActivity.this);
                    SharedPreferences.Editor edit=store.edit().putBoolean("experimentalTools",enabled);
                    if(enabled)edit.putBoolean("toolsExpanded",true);
                    edit.apply();
                    dialog.dismiss();home();
                    toast(getString(enabled?R.string.experiments_on:R.string.experiments_off));
                }
            });
        }else version.setClickable(false);
        dialog.show();
    }
    boolean bluetoothTools(){
        if(!phone()||!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH))
            return false;
        android.bluetooth.BluetoothManager manager=getSystemService(android.bluetooth.BluetoothManager.class);
        // An adapter can be switched off or awaiting Nearby Devices permission.
        return manager!=null&&manager.getAdapter()!=null;
    }
    private void refreshTools(){
        if(toolbox==null)return;
        toolbox.removeAllViews();
        if(bluetoothTools())toolRow(toolbox,new int[]{R.string.tool_bt,R.string.bt_game,R.string.net_keys},
                ()->bluetooth(false),()->bluetooth(true),()->network(false));
        else toolRow(toolbox,new int[]{R.string.net_keys},()->network(false));
        toolRow(toolbox,new int[]{R.string.otp_title},()->startActivity(new android.content.Intent(this,OtpActivity.class)));
        usbTools(toolbox,UsbGadgetInput.probe(false)==R.string.usb_keys,UsbGadgetInput.probe(true)==R.string.usb_game);
        if(experiments(this))toolRow(toolbox,new int[]{R.string.tool_mirror,R.string.serial_title},
                ()->network(true),()->startActivity(new android.content.Intent()
                        .setClassName(this,"io.github.robotou.ssh.SerialActivity")));
    }
    void usbTools(LinearLayout group,boolean keys,boolean game){
        if(keys&&game)toolRow(group,new int[]{R.string.usb_keys,R.string.usb_game},()->usbInput(false),()->usbInput(true));
        else if(keys||game)toolRow(group,new int[]{game?R.string.usb_game:R.string.usb_keys},()->usbInput(game));
    }
    private void toolRow(LinearLayout group,int[] labels,Runnable... actions){
        LinearLayout row=controls();
        for(int i=0;i<labels.length;i++){
            Button b=button(getString(labels[i]),actions[i]);
            b.setTextColor(palette.highlight);b.setBackground(fill(palette.card));b.setSingleLine();b.setPadding(dp(2),0,dp(2),0);
            b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);
            p.setMargins(dp(2),dp(5),dp(2),0);row.addView(b,p);
        }
        group.addView(row);
    }
    private void network(boolean mirror){
        startActivity(new android.content.Intent(this,BluetoothInputActivity.class)
                .putExtra("network",true).putExtra("mirror",mirror));
    }
    private void usbInput(boolean game){
        startActivity(new android.content.Intent(this,BluetoothInputActivity.class)
                .putExtra("usbHid",true).putExtra("game",game));
    }
    private void bluetooth(boolean game){
        startActivity(new android.content.Intent(this,BluetoothInputActivity.class).putExtra("game",game));
    }
    private void clipboard(Tab s){
        if(current!=s)open(s);
        SshConnection ssh=connection(s.id);
        if(!matches(s,ssh)){toast(getString(R.string.connect_first));return;}
        if(clipboard!=null)clipboard.close();
        clipboard=new SshClipboard(this,s,ssh);
    }
    private void hostInfo(Tab s){
        if(current!=s)open(s);
        new HostInfo(this,s,connection(s.id),monitor,()->edit(s.host));
    }
    void files(Tab s,android.net.Uri clip){
        files(s,clip,null,null);
    }
    void files(Tab s,android.net.Uri clip,String directory,String selected){
        if(current!=s)open(s);
        SshConnection ssh=connection(s.id);
        if(!matches(s,ssh)){toast(getString(R.string.connect_first));return;}
        pane.clearModifiers();
        if(browser!=null)browser.close();
        browser=new RemoteBrowser(this,s,ssh,clip,directory,selected);
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(browser!=null)browser.result(request,result,data);
    }
    private String copyIdLabel(){return getString(R.string.install_device_key);}
    private void confirmDeviceKey(Tab s){
        String profile=s.host.optString("id");
        SshConnection ssh=connection(s.id);
        if(!trusted(ssh)){toast(getString(R.string.verify_again));return;}
        if(installingKeys.contains(profile)){toast(getString(R.string.installing_key));return;}
        long version=credentials.revision(profile);
        String action=credentials.hasDeviceKey(profile)?getString(R.string.reuse_key)
                :getString(R.string.generate_key);
        String target=address(s.host);
        ask(copyIdLabel(),target+"\n\n"+action+"\n"+getString(R.string.device_key_notice),()->{
            if(connection(s.id)!=ssh || !trusted(ssh) || version!=credentials.revision(profile)){
                toast(getString(R.string.credentials_changed));return;
            }
            if(!installingKeys.add(profile))return;
            toast(getString(R.string.testing_key));
            String binding=CredentialStore.binding(s.host,profile,true);
            new Thread(()->{
                String fingerprint=null;
                byte[] key=null;
                try{
                    if(credentials.hasDeviceKey(profile)){
                        key=credentials.read("device."+profile,binding,true)[1];
                    }else{
                        key=DeviceIdentity.generate();
                        String sealed=CredentialStore.seal(binding,new byte[0],key);
                        if(!credentials.stageDeviceKey(profile,version,sealed))return;
                    }
                    if(credentials.revision(profile)==version && trusted(ssh))
                        fingerprint=DeviceIdentity.installAndVerify(ssh.onlineSession(),key,ssh.route);
                }catch(Exception failed){
                    // Never surface host output or key material in errors.
                }finally{
                    if(key!=null)Arrays.fill(key,(byte)0);
                    String verified=fingerprint;
                    runOnUiThread(()->{
                        installingKeys.remove(profile);
                        if(isFinishing()||isDestroyed())return;
                        boolean ok=verified!=null && connection(s.id)==ssh && trusted(ssh)
                                && credentials.selectDeviceKey(profile,version,verified);
                        String message=ok?getString(R.string.key_verified)+"\n"+verified
                                :getString(R.string.key_unverified);
                        new HandedDialog(this).setTitle(target).setMessage(message)
                                .setPositiveButton(android.R.string.ok,null).show();
                    });
                }
            },"ssh-copy-id").start();
        });
    }
    private void scrolling(Tab s){
        if(current!=s)open(s);
        TerminalPane view=pane;
        String[] choices={getString(R.string.scroll_auto),
                getString(R.string.scroll_local),
                getString(R.string.scroll_remote)};
        new HandedDialog(this).setTitle(getString(R.string.scroll_title))
            .setSingleChoiceItems(choices,view.scrollMode().ordinal(),(d,i)->{
                if(pane==view)view.scrollMode(TerminalPane.ScrollMode.values()[i]);
                d.dismiss();
            })
            .setNeutralButton(getString(R.string.oldest_local),(d,w)->{if(pane==view)view.jump(true);})
            .setPositiveButton(getString(R.string.latest_local),(d,w)->{if(pane==view)view.jump(false);})
            .show();
    }
    private void terminalPassword(Tab s){
        if(current!=s)open(s);
        SshConnection ssh=connection(s.id);
        if(!matches(s,ssh)){toast(getString(R.string.connect_first));return;}
        pane.clearModifiers();
        long serial=s.outputSerial;
        PasswordInput input=new PasswordInput(this,R.string.terminal_password);
        TextView note=text(getString(R.string.password_warning),14,palette.mute);
        input.addView(note,0);
        AlertDialog dialog=new HandedDialog(this).setTitle(getString(R.string.terminal_password)+" · "+s.label())
                .setMessage(address(s.host)).setView(input).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(getString(R.string.send_password),null).create();
        input.show(dialog);
        Button send=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setOnClickListener(v->{
            if(!dialog.isShowing()||!send.isEnabled())return;
            CharSequence value=input.field.getText();
            if(value.length()==0||value.length()>4096||value.chars().anyMatch(Character::isISOControl)){
                input.field.setError(getString(R.string.single_line_password));return;
            }
            send.setEnabled(false);
            if(serial==s.outputSerial&&matches(s,ssh)){
                signal(s,Signal.NONE);
                ssh.sendPassword(input.take());
            }
            else toast(getString(R.string.password_not_sent));
            dialog.dismiss();
        });
    }
    private String endLabel(){return getString(R.string.shutdown_remove);}
    private String remoteName(Tab s){return s.mode.equals("tmux")?"robotou-"+s.id:s.remote;}
    private void forgetRecord(Tab s){
        ask(getString(R.string.remove_record),s.label()+"\n"+address(s.host)+"\n"+
                getString(R.string.remove_record_warning),()->{
            if(s.active())return;
            records.remove(s);s.buffer=null;save();if(current==s)home();else render();
        });
    }
    private void confirmEnd(Tab s){
        if(s.ending!=null||!records.contains(s))return;
        String state=s.state,name=remoteName(s);
        boolean live=state.equals("online");
        if(s.active()&&!live&&!s.waiting()){
            toast(getString(R.string.wait_for_connection));return;
        }
        if(!live&&(!s.started||!s.persistent())){forgetRecord(s);return;}
        SshConnection ssh=connection(s.id);
        String effect=s.persistent()?getString(R.string.end_session_warning)
            :getString(R.string.close_ssh_warning);
        String identity=s.label()+"\n"+address(s.host)+"\n"+s.mode+"  "+name;
        if(!live)effect+="\n"+getString(R.string.shutdown_login);
        AlertDialog prompt=new HandedDialog(this).setTitle(endLabel()).setMessage(identity+"\n\n"+effect)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(endLabel(),null).show();
        Button confirm=prompt.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setOnClickListener(v->{
            if(!prompt.isShowing()||!confirm.isEnabled())return;
            confirm.setEnabled(false);prompt.dismiss();
            if(!records.contains(s)||!s.state.equals(state)||!remoteName(s).equals(name)
                    ||s.ending!=null||connection(s.id)!=ssh||(live&&!trusted(ssh))){
                toast(getString(R.string.session_changed));return;
            }
            if(!s.persistent()){detach(s);return;}
            SessionShutdown target;
            try{target=new SessionShutdown(s.mode,s.id,s.remote);}
            catch(IllegalArgumentException invalid){toast(getString(R.string.invalid_session));return;}
            cancelTimer(s);s.automatic=false;s.ending=target;s.state="ending";update();
            if(!live){
                action(json("action","open","id",s.id,"profile",s.host.optString("id"),
                        "host",s.host.optString("host"),"port",s.host.optInt("port"),
                        "user",s.host.optString("user"),"key",s.host.optBoolean("key"),
                        "mode",s.mode,"remote",s.remote,"dial",s.host.optString("dial"),"resume",true,"autoInstall",false));
                return;
            }
            new Thread(()->{
                try{ssh.endSession(target);}
                catch(Exception failed){
                    runOnUiThread(()->{
                        if(!isDestroyed()&&s.ending==target&&connection(s.id)==ssh)
                            endFailed(s,trusted(ssh)?"online":"offline");
                    });
                }
            },"end-session").start();
        });
    }
    @Override protected SessionShutdown pendingShutdown(String id){
        Tab s=find(id);return s==null?null:s.ending;
    }
    private void endFailed(Tab s,String state){
        s.ending=null;s.state=state;update();
        if(!state.equals("cancelled"))
            toast(getString(R.string.shutdown_failed));
    }
    private void finishEnd(Tab s){
        stopLabels(s);cancelTimer(s);s.ending=null;s.state="offline";s.buffer=null;
        records.remove(s);save();
        if(current==s)home();else update();
        toast(getString(R.string.shutdown_complete));
    }
    private void sessionSettings(Tab s){
        menu(getString(R.string.settings),new String[]{
            getString(R.string.scroll_title),HandedRow.label(this),
            getString(R.string.help)},
            ()->scrolling(s),()->HandedRow.toggle(this),this::help);
    }
    private void sessionManagement(Tab s){
        menu(s.label()+"\n"+address(s.host),new String[]{
            getString(R.string.host_info),getString(R.string.terminal_password),copyIdLabel(),endLabel()},
            ()->hostInfo(s),()->terminalPassword(s),()->confirmDeviceKey(s),()->confirmEnd(s));
    }
    private void sessionMenu(Tab s){
        if(s.ending!=null){toast(stateLabel(s));return;}
        String title=s.label()+"\n"+address(s.host);
        String rename=getString(R.string.rename_session);
        if(s.waiting()){
            menu(title,new String[]{getString(R.string.stop_retry),rename,endLabel()},
                    ()->stopRetry(s),()->rename(s),()->confirmEnd(s));
        }else if(!s.active()){
            String forget=getString(R.string.remove_record),connect=getString(R.string.connect);
            if(s.started&&s.persistent())
                menu(title,new String[]{connect,rename,endLabel(),forget},
                    ()->open(s),()->rename(s),()->confirmEnd(s),()->forgetRecord(s));
            else menu(title,new String[]{connect,rename,forget},()->open(s),()->rename(s),()->forgetRecord(s));
        }else{
            String detach=getString(R.string.disconnect);
            Runnable disconnect=()->ask(detach,
                s.persistent()?getString(R.string.disconnect_persistent):getString(R.string.disconnect_ssh),
                ()->detach(s));
            if(!"online".equals(s.state)){
                if(s==current)menu(title,new String[]{rename,detach},()->rename(s),disconnect);
                else menu(title,new String[]{getString(R.string.open),rename,detach},()->open(s),()->rename(s),disconnect);
                return;
            }
            // A session row needs Open. The active terminal already has the session open.
            boolean here=s==current;
            if(here){
                menu(title,new String[]{getString(R.string.find_terminal),getString(R.string.bt_clip),rename,getString(R.string.settings),
                    getString(R.string.session_manage),detach},
                    this::findText,()->clipboard(s),()->rename(s),
                    ()->sessionSettings(s),()->sessionManagement(s),disconnect);
                return;
            }
            menu(title,new String[]{
                getString(R.string.open),getString(R.string.bt_clip),rename,getString(R.string.settings),getString(R.string.session_manage),detach},
                ()->open(s),()->clipboard(s),()->rename(s),
                ()->sessionSettings(s),()->sessionManagement(s),disconnect);
        }
    }
    void detach(Tab s){
        stopLabels(s);
        cancelTimer(s);s.automatic=false;
        action(json("action","detach","id",s.id));
        s.state="offline";s.buffer=null;
        if(!s.persistent()||!s.started)records.remove(s);
        if(current==s)home();else render();save();
    }
    private void update(){
        if(current==null){render();return;}
        if(split!=null){
            if(!"online".equals(current.state)||!"online".equals(split.other().state)){
                collapseSplit();return;
            }
            split.refresh();
        }
        updateSide();
        heading.setText(current.label());
        boolean online="online".equals(current.state);
        folder.setEnabled(online);
        folder.setAlpha(online?1f:.4f);
        String indicator="";
        for(Tab tab:records)if(tab!=current){
            if(tab.signal==Signal.ATTENTION&&!badge(tab).isEmpty()){indicator="⚠ ";break;}
            if(tab.signal==Signal.FAILED&&!badge(tab).isEmpty())indicator="✕ ";
            else if(tab.signal==Signal.DONE&&!badge(tab).isEmpty()&&!indicator.equals("✕ "))indicator="✓ ";
            else if(tab.unread&&indicator.isEmpty())indicator="● ";
        }
        String tabsLabel=indicator+getString(R.string.tabs);
        tabsButton.setText(tabsLabel);
        String target=current.candidate==null?displayAddress(current.host):address(current.host)+" → "+current.candidate;
        String detail=badge(current)+(current.state.equals("online")?"● ":stateLabel(current)+" · ")+target;
        status.setText(detail);
        monitor.sync();
        status.setTextColor(current.state.equals("online")?palette.highlight:palette.mute);
        boolean pending=current.waiting()||current.automatic;
        retry.setVisibility(current.active()&&!pending?View.GONE:View.VISIBLE);
        newSession.setVisibility(current.canStartNew()?View.VISIBLE:View.GONE);
        retry.setText(pending?getString(R.string.stop_retry):current.started&&current.persistent()?getString(R.string.resume):getString(R.string.reconnect));
    }
    Tab find(String id){for(Tab s:records)if(s.id.equals(id))return s;return null;}
    @Override protected void output(String id,byte[] data){
        Tab s=find(id);
        try{
            if(s!=null&&s.buffer!=null){
                s.outputSerial++;
                s.buffer.append(data);
                Signal next=s.signals.read(data);
                if(next!=Signal.NONE)signal(s,next);
                else if(s.signals.watching()&&s.signals.returned(s.buffer.cursorLine()))signal(s,Signal.DONE);
                if(s==current)pane.postInvalidateOnAnimation();
                else if(split!=null&&split.contains(s))split.view(s).postInvalidateOnAnimation();
                else if(!s.unread){s.unread=true;update();}
            }
        }finally{consumed(id);}
    }
    @Override protected void post(String event,String id,String value){
        Tab s=find(id);
        switch(event){
            case "state" -> {
                if(s==null)return;
                if(s.ending!=null){
                    if(value.equals("ended"))finishEnd(s);
                    else if(!value.equals("connecting"))endFailed(s,value);
                    return;
                }
                onConnectionState(s,value);
                // A failed relocation has no session to retry. In particular, never
                // let Retry turn a failed tmux address check into a new shell.
                boolean rejected=s.candidate!=null && !s.active();
                if(rejected || "verified".equals(value) || (!s.started && ROBOTOU.equals(s.mode) && "cancelled".equals(value))){
                    if(rejected)toast(s.candidate+" · "+stateLabel(s));
                    else if("verified".equals(value))toast(getString(R.string.done));
                    records.remove(s);
                    if(s==current)home();else update();
                    return;
                }
                if(s==current&&!value.equals("online")){
                    closePreview();
                    if(browser!=null)browser.close();
                }
                if(value.equals("opening")||value.equals("online")){
                    if(!s.started){s.started=true;save();}
                    if(value.equals("online")&&s.buffer!=null){
                        action(json("action","size","id",id,"cols",s.buffer.cols(),"rows",s.buffer.rows()));
                        if(current==s)pane.requestFocus();
                    }
                }
                // A temporarily unavailable tmux must not turn an existing
                // session shortcut into a request to create a new shell.
                if(value.equals("noTmux")&&!s.resuming){s.started=false;save();}
                if((!s.active()||s.waiting())&&s!=current)s.buffer=null;
                update();
            }
            case "selected" -> {
                if(s==null)return;
                s.remote=value;s.started=true;
                save();update();
            }
            case "paste" -> {if(s!=null&&s==current&&s.buffer!=null)s.buffer.paste(value);}
            case "saveFailed" -> toast(getString(R.string.credentials_failed));
            case "emptyClip" -> toast(getString(R.string.clipboard_empty));
            case "largeClip" -> toast(getString(R.string.clipboard_too_large));
            case "forgot" -> toast(getString(R.string.trust_removed));
        }
    }
    private void licenses(){
        String[] files={"NOTICE.txt","termux-LICENSE.md","GPL-3.0-only.txt","Apache-2.0.txt",
                "wcwidth-LICENSE.txt","jsch-LICENSE.txt","JZlib-LICENSE.txt","jBCrypt-LICENSE.txt","bc-LICENSE.txt","usb-serial-LICENSE.txt","commonmark-LICENSE.txt","jsoup-LICENSE.txt"};
        String[] titles={"NOTICE · robotou Mobile","Termux v0.118.3","GPL-3.0-only","Apache-2.0",
                "wcwidth","JSch 2.28.9","JZlib","jBCrypt","Bouncy Castle 1.83","usb-serial-for-android 3.12.0","commonmark-java 0.24.0","jsoup 1.21.2"};
        new HandedDialog(this).setTitle(R.string.licenses).setItems(titles,(dialog,i)->{
            try(var reader=new java.io.InputStreamReader(getAssets().open(files[i]),java.nio.charset.StandardCharsets.UTF_8)){
                StringBuilder content=new StringBuilder();
                char[] buffer=new char[4096];
                int n;
                while((n=reader.read(buffer))!=-1)content.append(buffer,0,n);
                AlertDialog notice=new HandedDialog(this).setTitle(titles[i]).setMessage(content.toString())
                        .setNegativeButton(android.R.string.ok,null).show();
                TextView message=notice.findViewById(android.R.id.message);
                message.setTextIsSelectable(true);
                android.text.util.Linkify.addLinks(message,android.text.util.Linkify.WEB_URLS);
            }catch(java.io.IOException error){toast(getString(R.string.failed));}
        }).show();
    }
    private void privacy(){
        openLink("https://raw.githubusercontent.com/12Tall/robotou_mobile/main/PRIVACY.txt");
    }
    void openLink(String url){
        try{
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)));
        }catch(android.content.ActivityNotFoundException missing){
            new HandedDialog(this).setMessage(url).setPositiveButton(android.R.string.ok,null).show();
        }
    }
    private void support(){
        LinearLayout content=box(false);
        content.setPadding(dp(12),0,dp(12),dp(8));
        content.addView(text(getString(R.string.support_message),14,palette.ink));
        RadioGroup methods=new RadioGroup(this);
        methods.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton alipay=new RadioButton(this),paypal=new RadioButton(this);
        alipay.setId(View.generateViewId());paypal.setId(View.generateViewId());
        alipay.setText(R.string.alipay);paypal.setText(R.string.paypal);
        if(HandedRow.enabled(this)){expand(methods,alipay);expand(methods,paypal);}
        else{expand(methods,paypal);expand(methods,alipay);}
        content.addView(methods);
        ImageView code=new ImageView(this);
        code.setAdjustViewBounds(true);
        code.setMaxHeight(dp(Math.min(400,getResources().getConfiguration().screenHeightDp/2)));
        content.addView(code,MATCH_PARENT,WRAP_CONTENT);
        methods.setOnCheckedChangeListener((group,id)->{
            boolean ali=id==alipay.getId();
            code.setContentDescription(ali?alipay.getText():paypal.getText());
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inSampleSize=ali?2:1;
            code.setImageBitmap(android.graphics.BitmapFactory.decodeResource(getResources(),
                    ali?R.drawable.support_alipay:R.drawable.support_paypal,options));
        });
        methods.check(paypal.getId());
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        new HandedDialog(this).setTitle(R.string.support_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.ok,null).show();
    }
    private void help(){
        String body=getString(R.string.help_body);
        new HandedDialog(this).setTitle("robotou · "+BuildConfig.VERSION_NAME).setMessage(body)
            .setNeutralButton(R.string.support_title,(d,w)->support())
            .setPositiveButton(android.R.string.ok,null).show();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0){
            int code=e.getKeyCode();
            if(current!=null&&e.isCtrlPressed()&&e.isShiftPressed()&&code==KeyEvent.KEYCODE_F){
                findText();return true;
            }
            if(e.isAltPressed()&&code==KeyEvent.KEYCODE_K){help();return true;}
            if(e.isAltPressed()&&code==KeyEvent.KEYCODE_A){
                Object focused=getCurrentFocus()==null?null:getCurrentFocus().getTag();
                if(current!=null)sessionMenu(current);
                else if(focused instanceof Tab s)sessionMenu(s);
                else if(focused instanceof JSONObject h)hostMenu(h);
                else if(!hosts.isEmpty())hostMenu(hosts.get(0));
                else edit(null);
                return true;
            }
            if(current==null){
                if(code==KeyEvent.KEYCODE_ESCAPE){onBackPressed();return true;}
                if((e.isAltPressed()&&code==KeyEvent.KEYCODE_N)||(e.isCtrlPressed()&&code==KeyEvent.KEYCODE_F)){
                    filter.requestFocus();return true;
                }
                if(!filter.hasFocus()&&code==KeyEvent.KEYCODE_N&&!e.isCtrlPressed()&&!e.isAltPressed()){edit(null);return true;}
                if(!filter.hasFocus()&&getCurrentFocus()!=null&&getCurrentFocus().getTag() instanceof Tab s){
                    if(code==KeyEvent.KEYCODE_F2){rename(s);return true;}
                    if(code==KeyEvent.KEYCODE_FORWARD_DEL){confirmEnd(s);return true;}
                }
                if(!filter.hasFocus()&&getCurrentFocus()!=null&&getCurrentFocus().getTag() instanceof JSONObject h){
                    if(code==KeyEvent.KEYCODE_F2){edit(h);return true;}
                    if(code==KeyEvent.KEYCODE_FORWARD_DEL){removeHost(h);return true;}
                }
            }
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed(){
        if(pane!=null&&pane.clearSelection())return;
        if(split!=null){collapseSplit();return;}
        if(current!=null)home();
        else if(filter.length()>0)filter.setText("");
        else moveTaskToBack(true);
    }
}
