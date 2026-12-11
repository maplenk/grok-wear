package si.zya.grokwear;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Bot photos decoded once and shared, through the real decoder: photos made the way RosterStream keeps them
 * (PhotoShrink's 160 px WebP). Emulator only.
 */
@RunWith(AndroidJUnit4.class)
public class AvatarPhotoCacheDeviceTest {
    private static final String TAG="AvatarPhotoCacheTest";
    /** A photo-like picture, kept the way the Bot list keeps it. */
    private static String keptPhoto(int seed){
        Random random=new Random(seed);Bitmap bitmap=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);int[] row=new int[256];
        for(int y=0;y<256;y++){for(int x=0;x<256;x++)row[x]=0xff000000|random.nextInt(0x1000000);bitmap.setPixels(row,0,256,0,y,256,1);}
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.PNG,100,out);bitmap.recycle();
        String kept=PhotoShrink.INSTANCE.shrink("data:image/png;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP));
        assertFalse(kept.isEmpty());return kept;
    }
    @Before public void clean(){BotAvatarView.forgetPhotos();}
    @After public void forget(){BotAvatarView.forgetPhotos();}

    @Test public void aPhotoIsDecodedOnceAndSharedAcrossRenders()throws Exception{
        List<String> photos=new ArrayList<>();for(int i=0;i<20;i++)photos.add(keptPhoto(i));
        long started=System.nanoTime();List<Bitmap> first=new ArrayList<>();
        for(String url:photos)first.add(BotAvatarView.cachedPhoto(url));
        long cold=System.nanoTime()-started;started=System.nanoTime();
        for(int i=0;i<photos.size();i++)assertSame("a second render reuses the decoded photo",first.get(i),BotAvatarView.cachedPhoto(photos.get(i)));
        long warm=System.nanoTime()-started;
        Log.i(TAG,"20 photos: first render "+cold/1000+" us, next render "+warm/1000+" us");
        // The same pixels as decoding it on its own.
        Bitmap alone=BotAvatarView.decodePhoto(photos.get(0));assertTrue(alone.sameAs(first.get(0)));
        // Not a photo: nothing is cached for it.
        int before=BotAvatarView.cachedPhotoBytes();
        assertNull(BotAvatarView.cachedPhoto("data:image/svg+xml;base64,PHN2Zz4="));assertNull(BotAvatarView.cachedPhoto(null));
        assertEquals(before,BotAvatarView.cachedPhotoBytes());
    }
    @Test public void aViewLeavingTheScreenDoesNotRecycleAPhotoAnotherViewDraws()throws Exception{
        String url=keptPhoto(7);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
            BotAvatarView leaving=new BotAvatarView(context),staying=new BotAvatarView(context);
            assertTrue(leaving.setPhotoDataUrl(url));assertTrue(staying.setPhotoDataUrl(url));
            Bitmap shared=BotAvatarView.cachedPhoto(url);
            // As render() does: the old screen's views are detached while the new screen's draw the same photo.
            leaving.onDetachedFromWindow();
            assertFalse("the photo stays drawable",shared.isRecycled());assertSame(shared,BotAvatarView.cachedPhoto(url));
            staying.layout(0,0,100,100);staying.draw(new Canvas(Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888)));
        });
    }
    @Test public void theCacheStaysWithinItsBudgetAndSignOutEmptiesIt()throws Exception{
        // At least the budget's worth of photos: the oldest give way, the total never passes it.
        int each=0;for(int i=0;i<60;i++){Bitmap b=BotAvatarView.cachedPhoto(keptPhoto(100+i));each=b.getByteCount();
            assertTrue(BotAvatarView.cachedPhotoBytes()<=BotAvatarView.PHOTO_CACHE_BYTES);}
        assertTrue("60 photos are more than the budget",60L*each>BotAvatarView.PHOTO_CACHE_BYTES);
        assertTrue(BotAvatarView.cachedPhotoBytes()>BotAvatarView.PHOTO_CACHE_BYTES/2);
        BotAvatarView.forgetPhotos();assertEquals(0,BotAvatarView.cachedPhotoBytes());
    }
}
