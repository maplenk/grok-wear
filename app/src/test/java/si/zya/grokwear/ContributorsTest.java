package si.zya.grokwear;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Settings → About thanks the same people as the README's table, from .all-contributorsrc. */
public class ContributorsTest {
    @Test public void theAppThanksEveryoneInTheContributorsFile() throws Exception {
        Path file=Paths.get("../.all-contributorsrc");
        if(!Files.exists(file))file=Paths.get(".all-contributorsrc");
        JSONArray people=new JSONObject(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)).getJSONArray("contributors");
        List<String> logins=new ArrayList<>();
        for(int i=0;i<people.length();i++)logins.add(people.getJSONObject(i).getString("login"));
        assertTrue(logins.size()>0);
        assertArrayEquals(logins.toArray(new String[0]),BuildConfig.CONTRIBUTORS);
    }
}
