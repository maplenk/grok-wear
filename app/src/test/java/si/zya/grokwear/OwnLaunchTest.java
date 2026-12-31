package si.zya.grokwear;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

/** Only Grok Wear's own launches may start a call or open a chat (NoticeActionsDeviceTest checks the entry points). */
public class OwnLaunchTest {
    private static final String SAVED="0123456789abcdef0123456789abcdef";

    @Test public void onlyTheWholeSavedTokenMatches(){
        assertTrue(OwnLaunch.matches(SAVED,SAVED));
        for(String given:new String[]{null,"",SAVED.substring(1),SAVED+"0",SAVED.toUpperCase(java.util.Locale.ROOT)})assertFalse(OwnLaunch.matches(SAVED,given));
    }
    @Test public void aMissingTokenMatchesNothing(){
        assertFalse(OwnLaunch.matches("",""));assertFalse(OwnLaunch.matches(null,null));assertFalse(OwnLaunch.matches("short","short"));
    }
    /** The assistant button, complications and notices must keep using the alias other apps can't start, or they stop working. */
    @Test public void theAppsOwnLaunchersUseTheNonExportedAlias()throws Exception{
        for(String name:new String[]{"GrokAssistantService","GrokAssistantSessionService","GrokComplicationService"}){
            String source=source(name);
            assertTrue(name,source.contains("ReplyAlertService.NOTICE_ACTIVITY"));assertFalse(name,source.contains("HomeActivity.class"));
        }
        assertTrue(source("ReplyAlertService").contains("new Intent(open).setClassName(context,NOTICE_ACTIVITY).setAction(\"open:\"+botId)"));
    }
    private static String source(String name)throws Exception{return new String(Files.readAllBytes(new File("src/main/java/si/zya/grokwear/"+name+".java").toPath()),"UTF-8");}
}
