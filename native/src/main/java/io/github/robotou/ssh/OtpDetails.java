package io.github.robotou.ssh;

import java.util.*;
import org.json.*;

/** Edit only our fields in Ente's codeDisplay object, retaining other providers' metadata. */
final class OtpDetails {
    final String note,tags,logo;
    final boolean pinned;
    private final JSONObject display;

    OtpDetails(OtpEntry entry){
        String json=entry==null?"":entry.displayJson();
        JSONObject fields=new JSONObject();
        if(!json.isEmpty()){
            try{fields=new JSONObject(json);}
            catch(JSONException|StackOverflowError malformed){/* Ignore malformed display metadata. */}
        }
        display=fields;
        note=fields.opt("note") instanceof String s?s:"";
        pinned=fields.optBoolean("pinned",false);
        logo=fields.opt("robotouLogo") instanceof String s?s:"";
        JSONArray raw=fields.optJSONArray("tags");
        List<String> names=new ArrayList<>();
        if(raw!=null)for(int i=0;i<raw.length();i++){
            if(raw.opt(i) instanceof String name)names.add(name);
        }
        tags=String.join(", ",normalize(names));
    }

    static List<String> normalize(List<String> names){
        Set<String> seen=new HashSet<>();
        List<String> tags=new ArrayList<>();
        for(String raw:names){
            String name=raw.trim();
            if(!name.isEmpty()&&seen.add(name.toLowerCase(Locale.ROOT)))tags.add(name);
        }
        return tags;
    }

    OtpEntry apply(OtpEntry entry,String note,String tags,boolean pinned,String logo){
        try{
            JSONObject fields=new JSONObject(display.toString());
            if(!note.equals(this.note))fields.put("note",note.trim().isEmpty()?null:note.trim());
            if(!tags.equals(this.tags)){
                List<String> values=normalize(Arrays.asList(tags.split("[,，]")));
                fields.put("tags",values.isEmpty()?null:new JSONArray(values));
            }
            if(pinned!=this.pinned)fields.put("pinned",pinned);
            if(!logo.equals(this.logo))fields.put("robotouLogo",logo.isEmpty()?null:logo);
            return entry.withDisplay(fields.length()==0?"":fields.toString());
        }catch(JSONException|StackOverflowError invalid){throw new IllegalArgumentException();}
    }
}
