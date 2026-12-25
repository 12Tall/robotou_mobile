package io.github.robotou.ssh;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

abstract class SshActivity extends Activity {
    private static final int PICK_KEY = 31;
    private final Map<String, SshConnection> tabs = new HashMap<>();
    private SharedPreferences pins;
    // Only the native app enables local storage. Web content has no access.
    protected CredentialStore credentials;

    protected String localSessionName(String id,String remote){return null;}
    protected void sessionSelected(String id,String remote,String alias){post("selected",id,remote);}

    // Called on the UI thread, where the native client owns its saved tab records.
    CharSequence[] sessionChoices(String id,java.util.List<RobotouServer.Entry> entries){
        CharSequence[] choices=new CharSequence[entries.size()+1];
        choices[0]=getString(R.string.create);
        for(int i=0;i<entries.size();i++){
            RobotouServer.Entry entry=entries.get(i);
            String alias=entry.alias==null?localSessionName(id,entry.name):entry.alias;
            String ref=entry.name.matches("robotou-phone-[0-9a-f]{32}")
                    ?"…"+entry.name.substring(entry.name.length()-8):entry.name;
            boolean named=alias!=null&&!alias.isEmpty();
            String title=named?alias:ref;
            String detail=(named?ref+" · ":"")+getString(R.string.clients,entry.clients);
            if(!entry.directory.isEmpty())detail+="\n"+getString(R.string.remote_directory,entry.displayDirectory());
            android.text.SpannableString label=new android.text.SpannableString(title+"\n"+detail);
            label.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,title.length(),0);
            label.setSpan(new android.text.style.RelativeSizeSpan(0.8f),title.length()+1,label.length(),0);
            choices[i+1]=label;
        }
        return choices;
    }

    protected final boolean hasPin(JSONObject host){
        return pins.contains(SshConnection.endpoint(host.optString("host"),host.optInt("port")));
    }
    protected boolean canChooseSession(String id){return true;}
    protected void dialVerified(String id,String address) {}
    protected void sessionsVerified(String id,java.util.List<RobotouServer.Entry> entries) {}
    protected void pinForgotten(String endpoint) {}

    // Native UI only. Do not accept destructive operations in WebView messages.
    protected SessionShutdown pendingShutdown(String id) { return null; }

    private JSONObject choosing;
    private ClipboardManager clipboard;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Allow user screenshots. The password/passphrase dialog protects its own window.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        pins = getSharedPreferences("pins", MODE_PRIVATE);
        clipboard = getSystemService(ClipboardManager.class);
    }

    protected abstract void post(String action, String id, String value);
    protected abstract void output(String id, byte[] bytes);

    protected SshRoute routeFor(String profile,String target) { return null; }

    protected final SshConnection connection(String id) { return tabs.get(id); }

    protected final boolean trusted(SshConnection connection) {
        return connection != null && connection.trustedBy(endpoint -> pins.getString(endpoint, null));
    }

    protected final void consumed(String id) {
        SshConnection connection = tabs.get(id);
        if (connection != null) connection.consumed();
    }

    protected final void sendBytes(String id, byte[] bytes) {
        SshConnection connection = tabs.get(id);
        if (connection != null) connection.send(bytes);
    }

    protected final void receive(JSONObject m) throws JSONException {
        String id = m.optString("id");
        SshConnection tab = tabs.get(id);
        switch (m.getString("action")) {
            case "open" -> {
                if (!id.matches("[a-f0-9]{32}") || tab != null || choosing != null || tabs.size() >= 8) {
                    post("state", id, "busy");
                    return;
                }
                String endpoint=SshConnection.endpoint(m.getString("host"),m.getInt("port"));
                if (credentials!=null && credentials.has(m.optString("profile")) && pins.contains(endpoint)) {
                    connect(m,null,null,false);
                } else if (m.optBoolean("automatic")) {
                    post("state",id,"unlock");
                } else if (m.optBoolean("key")) {
                    choosing = m;
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                            .addCategory(Intent.CATEGORY_OPENABLE);
                    try { startActivityForResult(pick, PICK_KEY); }
                    catch (android.content.ActivityNotFoundException e) {
                        choosing = null;
                        post("state", id, "invalidKey");
                    }
                } else password(m, null);
            }
            case "data" -> {
                if (tab != null) tab.send(m.getString("data").getBytes(StandardCharsets.UTF_8));
            }
            case "ack" -> { if (tab != null) tab.consumed(); }
            case "size" -> { if (tab != null) tab.resize(m.getInt("cols"), m.getInt("rows")); }
            case "detach" -> {
                tabs.remove(id);
                if (tab != null) new Thread(tab::close).start();
            }
            case "forget" -> {
                String address = SshConnection.endpoint(m.getString("host"), m.getInt("port"));
                new HandedDialog(this).setTitle(getString(R.string.forget, address))
                        .setMessage(R.string.forget_note).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.forget_action, (d, w) -> {
                            pins.edit().remove(address).apply();
                            pinForgotten(address);
                            post("forgot", id, "");
                        }).show();
            }
            case "paste" -> {
                if (tab == null) return;
                ClipData clip = clipboard.getPrimaryClip();
                if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
                    post("emptyClip", id, "");
                    return;
                }
                String text = clip.getItemAt(0).getText().toString();
                if (text.length() > 65536) { post("largeClip", id, ""); return; }
                new HandedDialog(this).setTitle(getString(R.string.paste, m.getString("label")))
                        .setMessage(text).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.paste_action, (d, w) -> {
                            if (tabs.get(id) == tab) post("paste", id, text);
                        }).show();
            }
            case "copy" -> {
                String text = m.getString("data");
                if (!text.isEmpty() && text.length() <= 65536) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("robotou", text));
                    if (m.optBoolean("selection")) {
                        int lines = 1;
                        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
                        Toast.makeText(this, getString(R.string.copied_range, text.codePointCount(0, text.length()), lines),
                                Toast.LENGTH_SHORT).show();
                        getWindow().getDecorView().performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    } else if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
                }
            }
            case "background" -> moveTaskToBack(true);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_KEY || choosing == null) return;
        JSONObject m = choosing;
        choosing = null;
        Uri uri = data == null ? null : data.getData();
        if (result == RESULT_OK && uri != null && "content".equals(uri.getScheme())) password(m, uri);
        else post("state", m.optString("id"), "cancelled");
    }

    private void password(JSONObject m, Uri selected) {
        PasswordInput layout=new PasswordInput(this,selected==null?R.string.password:R.string.passphrase);
        EditText field=layout.field;
        String id = m.optString("id");
        String title = m.optString("user") + "@" + m.optString("host") + ":" + m.optInt("port");
        if(credentials!=null&&!m.optString("dial").isEmpty())title+=" → "+m.optString("dial");
        CheckBox remember = new CheckBox(this);
        remember.setText(selected == null ? R.string.save_password : R.string.save_key);
        if (credentials != null) layout.addView(remember);
        AlertDialog dialog = new HandedDialog(this).setTitle(title).setView(layout)
                .setOnCancelListener(d -> post("state", id, "cancelled"))
                .setNegativeButton(android.R.string.cancel, (d, w) -> d.cancel())
                .setPositiveButton(R.string.connect, (d, w) -> {
                    byte[] secret=layout.take();
                    connect(m, selected, secret, remember.isChecked());
                }).create();
        layout.show(dialog);
        field.setOnEditorActionListener((v, action, e) -> {
            if (dialog.isShowing()) dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
    }

    private byte[] readSelected(Uri uri) throws IOException {
        try (InputStream stream = getContentResolver().openInputStream(uri)) {
            if (stream == null) throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) >= 0) {
                if (out.size() + count > 65536) throw new IOException();
                out.write(buffer, 0, count);
            }
            if (out.size() == 0) throw new IOException();
            return out.toByteArray();
        }
    }

    private void connect(JSONObject m, Uri selected, byte[] supplied, boolean remember) {
        String id = m.optString("id");
        String profile = m.optString("profile");
        SessionShutdown shutdown=pendingShutdown(id);
        String dial=credentials==null?"":m.optString("dial");
        String target=SshConnection.endpoint(m.optString("host"),m.optInt("port"));
        String requiredPin=dial.isEmpty()?null:pins.getString(target,null);
        String displayHost=dial.isEmpty()?m.optString("host"):dial;
        boolean stored = supplied==null;
        long version = credentials==null ? 0 : credentials.revision(profile);
        // Only native profiles can opt in. WebView messages always require confirmation.
        boolean autoInstall = credentials != null && m.optBoolean("autoInstall")
                && "robotou".equals(m.optString("mode")) && !m.optBoolean("resume");
        boolean device = stored && credentials.usesDeviceKey(profile);
        String binding = CredentialStore.binding(m, profile, device);
        class Listener implements SshConnection.Events, RobotouServer.Dialogs {
            SshConnection connection;
            boolean changed;
            String pending;
            boolean saveFailed;
            java.util.List<RobotouServer.Entry> snapshot;
            @Override public boolean verifyOnly(){
                return !dial.isEmpty() && m.optBoolean("verifyOnly") && shutdown==null;
            }
            @Override public void authenticated(){
                if(dial.isEmpty())return;
                runOnUiThread(()->{
                    if(!isDestroyed()&&!isFinishing()&&tabs.get(id)==connection
                            && requiredPin!=null && requiredPin.equals(pins.getString(target,null)))
                        dialVerified(id,dial);
                });
            }
            @Override public void listed(java.util.List<RobotouServer.Entry> entries){
                runOnUiThread(()->{if(tabs.get(id)==connection)snapshot=entries;});
            }
            @Override public boolean trust(String endpoint, String fingerprint) {
                CompletableFuture<Boolean> decision = new CompletableFuture<>();
                runOnUiThread(() -> {
                    if (tabs.get(id) != connection || isFinishing() || isDestroyed()) {
                        decision.complete(false);
                        return;
                    }
                    String previous = pins.getString(endpoint, null);
                    if(!dial.isEmpty() && (requiredPin==null || !requiredPin.equals(previous))){
                        decision.complete(false);
                        return;
                    }
                    if (stored && (previous == null || credentials.revision(profile)!=version)) {
                        decision.complete(false);
                        return;
                    }
                    if (previous != null) {
                        changed = !previous.equals(fingerprint);
                        decision.complete(!changed);
                        return;
                    }
                    new HandedDialog(SshActivity.this).setTitle(R.string.fingerprint)
                            .setMessage(getString(R.string.confirm, endpoint, fingerprint)
                                    + (autoInstall ? "\n\n" + getString(R.string.auto_install) : ""))
                            .setNegativeButton(android.R.string.cancel, (d, w) -> decision.complete(false))
                            .setOnCancelListener(d -> decision.complete(false))
                            .setPositiveButton(R.string.trust, (d, w) -> {
                                String current = pins.getString(endpoint, fingerprint);
                                changed = !current.equals(fingerprint);
                                if (tabs.get(id) != connection || decision.isDone() || changed) {
                                    decision.complete(false);
                                    return;
                                }
                                pins.edit().putString(endpoint, fingerprint).apply();
                                decision.complete(true);
                            }).show();
                });
                try { return decision.get(90, TimeUnit.SECONDS); }
                catch (Exception cancelled) { decision.cancel(false); return false; }
            }
            private boolean canChoose(){
                return !isFinishing()&&!isDestroyed()&&tabs.get(id)==connection&&canChooseSession(id);
            }
            private java.util.concurrent.Callable<String> workspaces;
            @Override public void workspaceQuery(java.util.concurrent.Callable<String> read){
                if(credentials!=null)workspaces=read;
            }
            // This loop runs on the SSH worker. Only an explicit tap fetches saved metadata.
            private int chooseTerminal(String title,java.util.List<RobotouServer.Entry> items){
                while(true){
                    int result=ask(title,null,items,false);
                    if(result!=-2)return result;
                    String body;
                    try{
                        String rows=SavedWorkspaces.format(workspaces.call());
                        body=rows.isEmpty()?getString(R.string.workspaces_empty)
                                :getString(R.string.workspaces_hint)+"\n\n"+rows;
                    }catch(Exception unavailable){body=getString(R.string.workspaces_failed);}
                    if(ask(getString(R.string.saved_workspaces),body,null,true)<0)return -1;
                }
            }
            private int ask(String title, String message, java.util.List<RobotouServer.Entry> items,boolean readOnly) {
                CompletableFuture<Integer> answer = new CompletableFuture<>();
                runOnUiThread(() -> {
                    if (!canChoose() || answer.isDone()) {
                        answer.complete(-1);
                        return;
                    }
                    AlertDialog.Builder dialog = new HandedDialog(SshActivity.this)
                            .setTitle(title)
                            .setNegativeButton(android.R.string.cancel, (d,w) -> answer.complete(-1))
                            .setOnCancelListener(d -> answer.complete(-1));
                    if (items != null){
                        dialog.setItems(sessionChoices(id,items), (d,i) ->
                                answer.complete(canChoose()?i:-1));
                        if(workspaces!=null)dialog.setNeutralButton(R.string.saved_workspaces,
                                (d,w)->answer.complete(canChoose()?-2:-1));
                    }else dialog.setMessage(message).setPositiveButton(readOnly?android.R.string.ok:R.string.install,
                            (d,w) -> answer.complete(canChoose()?0:-1));
                    AlertDialog shown=dialog.show();
                    answer.whenComplete((value,error)->runOnUiThread(()->{
                        if(!isDestroyed() && shown.isShowing())shown.dismiss();
                    }));
                });
                try { return answer.get(120, TimeUnit.SECONDS); }
                catch (Exception e) { answer.cancel(false); return -1; }
            }
            @Override public InputStream approveInstall(String arch, String asset) throws IOException {
                String target = m.optString("user")+"@"+m.optString("host")+":"+m.optInt("port");
                if (!autoInstall && ask(getString(R.string.setup), getString(R.string.setup_note, target, arch), null,false) != 0)
                    return null;
                return getAssets().open("servers/" + asset + ".payload");
            }
            @Override public boolean confirmCreate(String status){
                if(credentials==null)return true; // Preserve the legacy WebView flow.
                int msg=switch(status){
                    case "absent" -> R.string.server_absent;
                    case "idle" -> R.string.server_idle;
                    default -> R.string.no_terminals;
                };
                return chooseTerminal(getString(msg,displayHost),java.util.Collections.emptyList())==0;
            }
            @Override public String choose(java.util.List<RobotouServer.Entry> entries, String fresh) {
                String account=credentials==null?displayHost:m.optString("user")+"@"+displayHost;
                int which = chooseTerminal(getString(R.string.select_session,account),entries);
                if (which < 0) return null;
                if (which == 0) return fresh;
                return entries.get(which-1).name;
            }
            @Override public void selected(String name, String alias) {
                runOnUiThread(() -> {
                    if (tabs.get(id) == connection) sessionSelected(id,name,alias==null?localSessionName(id,name):alias);
                });
            }
            @Override public void installing() { state("installing"); }
            @Override public void state(String value) {
                runOnUiThread(() -> {
                    if (tabs.get(id) != connection) return;
                    if (!value.equals("connecting") && !value.equals("opening")
                            && !value.equals("online") && !value.equals("installing")) tabs.remove(id);
                    if(value.equals("online") && snapshot!=null && trusted(connection)){
                        sessionsVerified(id,snapshot);
                        snapshot=null;
                    }
                    if ((value.equals("online") || value.equals("ended") || value.equals("verified")) && remember) {
                        if (saveFailed || pending==null || !credentials.publish(profile,version,pending))
                            post("saveFailed",id,"");
                        pending=null;
                    }
                    post("state", id, changed ? "changed" : value);
                });
            }
            @Override public void output(byte[] data) {
                runOnUiThread(() -> {
                    if (tabs.get(id) == connection) SshActivity.this.output(id, data);
                });
            }
        }
        Listener listener = new Listener();
        SshConnection ssh;
        try {
            SshRoute route=routeFor(profile,m.optString("user")+"@"+m.optString("host")+":"+m.optInt("port"));
            if(!dial.isEmpty()){
                if(requiredPin==null||route==null)throw new IllegalArgumentException("unverified");
                route=route.dial(dial);
            }
            ssh = new SshConnection(m.optString("host"), m.optInt("port"), m.optString("user"), listener, route);
        } catch (IllegalArgumentException bad) {
            if(supplied!=null) Arrays.fill(supplied, (byte) 0);
            post("state", id, "offline");
            return;
        }
        listener.connection = ssh;
        tabs.put(id, ssh);
        ssh.keepAlive(m.optInt("keepAlive", 15));
        ssh.resize(m.optInt("cols", 80), m.optInt("rows", 24));
        new Thread(() -> {
            byte[] secret=supplied;
            byte[] key=null;
            try {
                if (stored) {
                    try {
                        byte[][] pair=credentials.read(device ? "device."+profile : profile,binding,device || m.optBoolean("key"));
                        secret=pair[0];
                        key=pair[1];
                    } catch (Exception unavailable) {
                        listener.state("unlock");
                        ssh.close();
                        return;
                    }
                } else {
                    if (selected!=null) key=readSelected(selected);
                    if (remember) {
                        try {listener.pending=CredentialStore.seal(binding,secret,key);}
                        catch (Exception unavailable) {listener.saveFailed=true;}
                    }
                }
                String mode = m.optString("mode");
                ssh.run(secret, key, mode.equals("plain") ? null : id, m.optBoolean("resume"),
                        mode.equals("robotou") ? listener : null, m.optString("remote"),shutdown);
            } catch (IOException | SecurityException bad) {
                listener.state("invalidKey");
                ssh.close();
            } finally {
                if(secret!=null)Arrays.fill(secret,(byte)0);
                if(key!=null)Arrays.fill(key,(byte)0);
            }
        }, "ssh-session").start();
    }


    protected final void closeConnections() {
        choosing = null;
        for (SshConnection connection : tabs.values()) new Thread(connection::close).start();
        tabs.clear();
    }

    @Override protected void onDestroy() {
        closeConnections();
        super.onDestroy();
    }
}
