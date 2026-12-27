package si.zya.grokwear;

import org.junit.Test;
import org.w3c.dom.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

/** Each icon in Settings has its launcher entry, and a fresh install shows exactly one. */
public final class AppIconTest {
    @Test public void everyIconHasOneLauncherEntryAndOnlyTheDefaultIsOn()throws Exception {
        Path file=Paths.get("src/main/AndroidManifest.xml");if(!Files.exists(file))file=Paths.get("app/src/main/AndroidManifest.xml");
        Document manifest=javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
        Set<String> launchers=new TreeSet<>(),on=new TreeSet<>(),expected=new TreeSet<>();
        for(String tag:new String[]{"activity","activity-alias"}){NodeList entries=manifest.getElementsByTagName(tag);
            for(int i=0;i<entries.getLength();i++){Element entry=(Element)entries.item(i);NodeList categories=entry.getElementsByTagName("category");
                for(int c=0;c<categories.getLength();c++)if(((Element)categories.item(c)).getAttribute("android:name").equals("android.intent.category.LAUNCHER")){
                    String name=entry.getAttribute("android:name").substring(1);launchers.add(name);
                    assertEquals("activity-alias",tag);assertEquals(".HomeActivity",entry.getAttribute("android:targetActivity"));
                    if(!entry.getAttribute("android:enabled").equals("false"))on.add(name);}}}
        for(AppIcon icon:AppIcon.values())expected.add(icon.alias);
        assertEquals(expected,launchers);
        // Watch buttons and shortcuts set before 0.9 point at this name.
        assertEquals(Collections.singleton("MainActivity"),on);assertEquals("MainActivity",AppIcon.FACE.alias);
    }
}
