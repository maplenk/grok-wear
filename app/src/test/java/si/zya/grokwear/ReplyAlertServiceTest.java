package si.zya.grokwear;

import static org.junit.Assert.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.parsers.DocumentBuilderFactory;
import org.json.JSONObject;
import org.junit.Test;
import org.w3c.dom.*;

public class ReplyAlertServiceTest {
    private static File main(String path){File f=new File("src/main/"+path);return f.exists()?f:new File("app/src/main/"+path);}

    @Test public void markReadDismissesImmediatelyAndMarksServerReadOrSkipsPreviewAndBrokenIds()throws Exception {
        AtomicBoolean dismissed=new AtomicBoolean();
        AtomicReference<String> marked=new AtomicReference<>();
        assertTrue(ReplyAlertService.executeMarkRead("bot-1",false,()->dismissed.set(true),marked::set));
        assertTrue(dismissed.get());assertEquals("bot-1",marked.get());

        // Preview alert dismisses without hitting the server.
        dismissed.set(false);marked.set(null);
        assertTrue(ReplyAlertService.executeMarkRead("bot-1",true,()->dismissed.set(true),marked::set));
        assertTrue(dismissed.get());assertNull(marked.get());

        // Server failure still dismisses safely.
        dismissed.set(false);
        assertFalse(ReplyAlertService.executeMarkRead("bot-1",false,()->dismissed.set(true),id->{throw new java.io.IOException("offline");}));
        assertTrue(dismissed.get());

        // Missing or malformed bot ids do nothing.
        char[] longId=new char[513];Arrays.fill(longId,'a');
        for(String bad:new String[]{null,"","bot\n1",new String(longId)}){
            dismissed.set(false);marked.set(null);
            assertEquals("",ReplyAlertService.markReadBotId(bad));
            assertFalse(ReplyAlertService.executeMarkRead(bad,false,()->dismissed.set(true),marked::set));
            assertFalse(dismissed.get());assertNull(marked.get());
        }
    }

    @Test public void alertChannelsKeepExistingIdsAndRouteByAlertType()throws Exception {
        // Existing channel IDs stay unchanged so users keep their sound settings.
        assertEquals("bot_replies",ReplyAlertService.REPLIES);
        assertEquals("reply_wait",ReplyAlertService.WAITING);
        assertEquals("bot_attention",ReplyAlertService.ATTENTION);
        assertEquals("system_alerts",ReplyAlertService.SYSTEM_ALERTS);

        assertEquals(ReplyAlertService.REPLIES,ReplyAlertService.channelFor(null));
        assertEquals(ReplyAlertService.REPLIES,ReplyAlertService.channelFor(new JSONObject().put("bot","a").put("text","Hi")));
        assertEquals(ReplyAlertService.ATTENTION,ReplyAlertService.channelFor(new JSONObject().put("bot","a").put("approval",true)));
        assertEquals(ReplyAlertService.ATTENTION,ReplyAlertService.channelFor(new JSONObject().put("bot","a").put("question",true)));
        assertEquals(ReplyAlertService.SYSTEM_ALERTS,ReplyAlertService.channelFor(new JSONObject().put("bot","a").put("usage",true)));
    }

    @Test public void officialNotificationWordsChannelsAndNonExportedMarkReadReceiverAreConfigured()throws Exception {
        Map<String,String> strings=new HashMap<>();
        Element root=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(main("res/values/strings.xml")).getDocumentElement();
        NodeList all=root.getElementsByTagName("string");
        for(int i=0;i<all.getLength();i++){Element s=(Element)all.item(i);strings.put(s.getAttribute("name"),s.getTextContent());}
        assertEquals("Bot messages",strings.get("channel_replies"));
        assertEquals("Needs your input",strings.get("channel_attention"));
        assertEquals("Account & system alerts",strings.get("channel_system_alerts"));
        assertEquals("Mark as read",strings.get("notice_mark_read"));
        assertEquals("Reply",strings.get("notice_reply"));
        assertEquals("Call",strings.get("action_call"));
        assertEquals("Waiting for you",strings.get("notice_needs_ok"));

        // Receiver is registered and non-exported so Mark as read works when the app isn't running.
        Element manifest=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(main("AndroidManifest.xml")).getDocumentElement();
        NodeList receivers=manifest.getElementsByTagName("receiver");
        boolean found=false;
        for(int i=0;i<receivers.getLength();i++){
            Element r=(Element)receivers.item(i);
            if(".ReplyAlertService$MarkReadReceiver".equals(r.getAttribute("android:name"))){
                assertEquals("false",r.getAttribute("android:exported"));
                found=true;
            }
        }
        assertTrue("MarkReadReceiver must be registered in AndroidManifest.xml",found);
    }
}
