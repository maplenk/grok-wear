package si.zya.grokwear;

import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

/** Contrast and colour guarantees for After-call, Chat and Settings across all 11 Bot colours and dynamic palettes. */
public class PagesLookTest {
    @After public void restoreLook(){Look.baseline();}

    @Test public void allElevenBotColorsMeetTextAndIconContrast(){
        Look.baseline();
        assertEquals(12,PagesLook.BOT_COLORS.length); // 11 official palette entries + placeholder fallback
        for(int bot:PagesLook.BOT_COLORS){
            String hex=Integer.toHexString(bot);
            // User chat bubble text >= 4.5:1 (and >= 7:1 on baseline dark).
            int userBg=PagesLook.userBubbleFill(bot);
            double userText=Look.contrast(PagesLook.userBubbleText(),userBg);
            assertTrue("user bubble text for "+hex+" was "+userText,userText>=4.5);
            // Pressed user bubble still reads cleanly.
            int userPressed=PagesLook.over(PagesLook.PRESS_WASH,userBg);
            assertTrue("pressed user bubble for "+hex,Look.contrast(PagesLook.userBubbleText(),userPressed)>=4.5);
            // Tinted Bot name on black and over After-call HOME glow (middle and bottom).
            int botName=Look.botText(bot);
            assertTrue("botText on black for "+hex,Look.contrast(botName,Look.BACKGROUND)>=4.5);
            int washMid=GlowDrawable.washMiddle(bot),washBot=GlowDrawable.washBottom(bot);
            assertTrue("white name over glow mid for "+hex,Look.contrast(Look.onSurface,washMid)>=4.5);
            assertTrue("secondary duration over glow mid for "+hex,Look.contrast(Look.onSurfaceVariant,washMid)>=4.5);
            assertTrue("saved green over glow mid for "+hex,Look.contrast(Look.tertiary,washMid)>=4.5);
            assertTrue("error red over glow mid for "+hex,Look.contrast(Look.error,washMid)>=4.5);
            // Glass StageButton white icon and Done pill text over HOME glow bottom (>= 4.5:1 text, >= 3:1 icon).
            int glassOverGlow=PagesLook.over(Look.GLASS_FILL,washBot);
            assertTrue("StageButton icon over glow bottom for "+hex,Look.contrast(0xffffffff,glassOverGlow)>=3.0);
            assertTrue("Done pill text over glow bottom for "+hex,Look.contrast(Look.onSurface,glassOverGlow)>=4.5);
            int donePressed=PagesLook.over(PagesLook.PRESS_WASH,glassOverGlow);
            assertTrue("Done pill pressed text for "+hex,Look.contrast(Look.onSurface,donePressed)>=4.5);
        }
    }

    @Test public void botBubbleAndSettingsCardsMeetTextAndGraphicContrast(){
        Look.baseline();
        int botBg=PagesLook.botBubbleFill();
        assertTrue("Bot bubble text",Look.contrast(Look.onSurface,botBg)>=4.5);
        assertTrue("Bot bubble pressed",Look.contrast(Look.onSurface,PagesLook.over(PagesLook.PRESS_WASH,botBg))>=4.5);
        // Settings rows: OFF and ON states.
        for(boolean on:new boolean[]{false,true}){
            int bg=PagesLook.rowFill(on);
            int title=PagesLook.over(PagesLook.rowTitle(on),bg);
            int detail=PagesLook.over(PagesLook.rowDetail(on),bg);
            int icon=PagesLook.over(PagesLook.rowIcon(on),bg);
            assertTrue("row title on="+on,Look.contrast(title,bg)>=4.5);
            assertTrue("row detail on="+on,Look.contrast(detail,bg)>=4.5);
            assertTrue("row icon on="+on,Look.contrast(icon,bg)>=3.0);
        }
        // Switch and radio essential graphics >= 3:1.
        assertTrue("switch on track",Look.contrast(Look.primary,PagesLook.rowFill(true))>=3.0);
        assertTrue("switch on thumb",Look.contrast(Look.onPrimary,Look.primary)>=3.0);
        assertTrue("switch off stroke",Look.contrast(Look.outline,PagesLook.rowFill(false))>=3.0);
        assertTrue("radio on",Look.contrast(Look.primary,PagesLook.rowFill(true))>=3.0);
        assertTrue("radio off",Look.contrast(Look.outline,PagesLook.rowFill(false))>=3.0);
        // Call primary button (white fill, dark icon) >= 3:1.
        assertTrue("primary button icon",Look.contrast(Look.onPrimary,Look.primary)>=3.0);
    }

    @Test public void dynamicPaletteUsesReadableContainers(){
        Look.baseline();
        Look.dynamic=true;
        Look.primaryContainer=0xff1b3a5c;Look.onPrimaryContainer=0xffe6f0ff;
        Look.surface=0xff1d2128;Look.onSurface=0xfff4f6fa;Look.onSurfaceVariant=0xffbcc4d0;
        assertTrue(Look.readable());
        assertEquals(Look.primaryContainer,PagesLook.userBubbleFill(0xff1084fe));
        assertEquals(Look.onPrimaryContainer,PagesLook.userBubbleText());
        assertTrue(Look.contrast(PagesLook.rowTitle(true),PagesLook.rowFill(true))>=4.5);
        assertTrue(Look.contrast(PagesLook.over(PagesLook.rowDetail(true),PagesLook.rowFill(true)),PagesLook.rowFill(true))>=4.5);
        assertTrue(Look.contrast(PagesLook.rowTitle(false),PagesLook.rowFill(false))>=4.5);
    }

    @Test public void alphaCompositingOverOpaqueBackground(){
        assertEquals(0xff000000,PagesLook.over(0x00ffffff,0xff000000));
        assertEquals(0xffffffff,PagesLook.over(0xffffffff,0xff000000));
        assertEquals(Look.mix(0xff000000,0xffffffff,128/255f),PagesLook.over(0x80ffffff,0xff000000));
    }
}
