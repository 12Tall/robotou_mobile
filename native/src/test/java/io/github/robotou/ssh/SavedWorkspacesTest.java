package io.github.robotou.ssh;

import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

public class SavedWorkspacesTest {
    @Test public void onlyShowTheNameAndRootWithoutConflatingSnapshotsAndTerminals()throws Exception{
        String data="""
            [{"name":"work","local_root":"/work","remote_root":null},
             {"name":"work","remote_target":"private","remote_root":"/remote","session_id":"opaque"},
             {"name":"one\\ntwo","local_root":"/bad\\u202epath"}]
            """;
        assertEquals("work\n/work\n\nwork\n/remote\n\none two\n/bad path",SavedWorkspaces.format(data));
        assertEquals("",SavedWorkspaces.format("[]"));
        for(String invalid:new String[]{"{}","null","[{}]","[{\"name\":\"ok\"},{}]","[{\"name\":42}]"})
            assertThrows(JSONException.class,()->SavedWorkspaces.format(invalid));
    }
}
