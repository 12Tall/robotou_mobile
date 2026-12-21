package io.github.robotou.ssh;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** Foreground-only Classic Bluetooth search. Only a row the user taps can trigger bonding. */
final class BluetoothSearch extends BroadcastReceiver {
    private final Activity page;
    private final BluetoothAdapter adapter;
    private final List<BluetoothDevice> results=new ArrayList<>();
    private final ArrayAdapter<String> labels;
    private final AlertDialog dialog;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean listening,scanning;

    BluetoothSearch(Activity page,BluetoothAdapter adapter,Consumer<BluetoothDevice> selected,Runnable settings){
        this.page=page;
        this.adapter=adapter;
        labels=new ArrayAdapter<>(page,android.R.layout.simple_list_item_1);
        dialog=new HandedDialog(page).setTitle(R.string.bt_search)
                .setAdapter(labels,(d,index)->{
                    BluetoothDevice device=results.get(index);
                    close();
                    selected.accept(device);
                })
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.settings,(d,i)->{close();settings.run();})
                .setPositiveButton(R.string.refresh,null).create();
        dialog.setOnDismissListener(d->close());
    }

    void open(){
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->scan());
        IntentFilter filter=new IntentFilter(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        if(Build.VERSION.SDK_INT>=33)page.registerReceiver(this,filter,Context.RECEIVER_EXPORTED);
        else page.registerReceiver(this,filter);
        listening=true;
        scan();
    }
    private void scan(){
        if(!listening||scanning)return;
        labels.clear();
        results.clear();
        dialog.setTitle(R.string.bt_search);
        try{
            scanning=adapter.startDiscovery();
            if(scanning){
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                main.postDelayed(this::finish,20000);
                return;
            }
        }catch(SecurityException|IllegalStateException denied){}
        finish();
    }
    @Override public void onReceive(Context context,Intent intent){
        if(!scanning||!dialog.isShowing())return;
        try{
            if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(intent.getAction())){
                if(!adapter.isDiscovering()){scanning=false;finish();}
                return;
            }
            Parcelable extra=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if(!(extra instanceof BluetoothDevice device)||results.contains(device)||results.size()>=100
                    ||device.getType()==BluetoothDevice.DEVICE_TYPE_LE)return;
            String name=device.getName();
            results.add(device);
            labels.add((name==null?"":name+" · ")+device.getAddress());
        }catch(SecurityException|IllegalStateException denied){finish();}
    }
    private void finish(){
        main.removeCallbacksAndMessages(null);
        if(scanning){
            try{adapter.cancelDiscovery();}catch(SecurityException|IllegalStateException ignored){}
            scanning=false;
        }
        if(dialog.isShowing()){
            dialog.setTitle(results.isEmpty()?R.string.bt_no_results:R.string.bt_choose);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
        }
    }
    void close(){
        if(listening){page.unregisterReceiver(this);listening=false;}
        finish();
        dialog.dismiss();
    }
}
