package com.termux.terminal;

import com.termux.view.PreviewTarget;

/** Per-emulator OSC 8 targets. Old cells expire instead of resolving to a reused slot. */
final class TerminalLinks {
    private final String[] targets=new String[256];
    private int latest;
    int active;

    void begin(String parameter){
        active=0;
        int separator=parameter.indexOf(';');
        if(separator<0||latest==Integer.MAX_VALUE)return;
        String target=PreviewTarget.hyperlink(parameter.substring(separator+1));
        if(target==null)return;
        active=++latest;
        targets[active%targets.length]=target;
    }

    String resolve(int id){
        return id<=0||id<=latest-targets.length?null:targets[id%targets.length];
    }
}
