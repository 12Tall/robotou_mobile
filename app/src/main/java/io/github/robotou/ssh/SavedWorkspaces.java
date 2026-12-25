package io.github.robotou.ssh;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Read-only desktop snapshots. Their names and paths are never terminal IDs or commands. */
final class SavedWorkspaces {
    private SavedWorkspaces(){}
    private static String field(JSONObject row,String key)throws JSONException{
        if(row.isNull(key))return "";
        if(!(row.get(key) instanceof String text))throw new JSONException("invalid workspace field");
        return text.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]"," ").trim();
    }
    static String format(String text)throws JSONException{
        JSONArray rows=new JSONArray(text);
        StringBuilder out=new StringBuilder();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            String name=field(row,"name");
            if(name.isEmpty())throw new JSONException("missing workspace name");
            String path=field(row,"remote_root");
            if(path.isEmpty())path=field(row,"local_root");
            if(out.length()>0)out.append("\n\n");
            out.append(name);
            if(!path.isEmpty())out.append('\n').append(path);
        }
        return out.toString();
    }
}
