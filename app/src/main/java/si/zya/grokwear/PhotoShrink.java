package si.zya.grokwear;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A Bot photo shrunk to the size the watch shows it. The official apps save a custom Bot photo as a
 * 256 px PNG, often 100–200 KB, and the service allows up to 1 MB; the largest avatar on the watch is
 * 64 dp, about 150 px. Each photo becomes a centered 160 px square WebP of a few KB, so every Bot in a
 * long list keeps its own photo. Anything that isn't a readable PNG, JPEG or WebP becomes "".
 */
final class PhotoShrink implements RosterStream.Photos {
    static final PhotoShrink INSTANCE=new PhotoShrink();
    static final int SIDE=160;
    private static final int CACHE_MAX_ENTRIES=256,CACHE_MAX_CHARS=1_500_000;
    private static final Cache CACHE=new Cache(PhotoShrink::shrinkUncached,CACHE_MAX_ENTRIES,CACHE_MAX_CHARS);
    private PhotoShrink(){}
    @Override public String shrink(String value){return CACHE.shrink(value);}
    /** Signing out forgets cached shrunk photos from memory. */
    static void forget(){CACHE.clear();}

    /**
     * Bounded process-memory LRU cache keyed by SHA-256 of the raw photo data URL so repeated 60 s roster
     * refreshes reuse shrunk WebPs instead of re-decoding and re-encoding 20–200 PNGs on every refresh.
     */
    static final class Cache implements RosterStream.Photos {
        private static final class DigestKey {
            final int length,hash;final byte[] sha256;
            DigestKey(int length,byte[] sha256){this.length=length;this.sha256=sha256;this.hash=31*length+Arrays.hashCode(sha256);}
            @Override public int hashCode(){return hash;}
            @Override public boolean equals(Object o){if(this==o)return true;if(!(o instanceof DigestKey))return false;DigestKey k=(DigestKey)o;return length==k.length&&Arrays.equals(sha256,k.sha256);}
        }
        private final RosterStream.Photos delegate;
        private final int maxEntries,maxChars;
        private int chars;
        private final LinkedHashMap<DigestKey,String> entries=new LinkedHashMap<>(32,.75f,true);
        Cache(RosterStream.Photos delegate,int maxEntries,int maxChars){this.delegate=delegate;this.maxEntries=maxEntries;this.maxChars=maxChars;}
        @Override public String shrink(String value){
            if(value==null||value.isEmpty())return "";
            DigestKey key=keyOf(value);
            if(key!=null){
                synchronized(this){String hit=entries.get(key);if(hit!=null)return hit;}
            }
            String result=delegate.shrink(value);
            if(result==null)result="";
            if(key!=null&&result.length()<=maxChars&&maxEntries>0){
                synchronized(this){
                    String prev=entries.put(key,result);
                    if(prev!=null)chars-=prev.length();
                    chars+=result.length();
                    while(entries.size()>maxEntries||chars>maxChars){
                        Map.Entry<DigestKey,String> oldest=entries.entrySet().iterator().next();
                        entries.remove(oldest.getKey());chars-=oldest.getValue().length();
                    }
                }
            }
            return result;
        }
        synchronized void clear(){entries.clear();chars=0;}
        private static DigestKey keyOf(String value){
            try{return new DigestKey(value.length(),MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
            catch(Exception unavailable){return null;}
        }
    }

    private static String shrinkUncached(String value){
        Bitmap source=null,square=null;
        try{int comma=value.indexOf(',');if(comma<0)return "";
            String header=value.substring(0,comma);
            if(!header.equals("data:image/png;base64")&&!header.equals("data:image/jpeg;base64")&&!header.equals("data:image/webp;base64"))return "";
            byte[] bytes=android.util.Base64.decode(value.substring(comma+1),android.util.Base64.NO_WRAP);
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
            if(bounds.outWidth<1||bounds.outHeight<1||bounds.outWidth>4096||bounds.outHeight>4096)return "";
            BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;options.inSampleSize=1;
            int shorter=Math.min(bounds.outWidth,bounds.outHeight);
            while(shorter/(options.inSampleSize*2)>=SIDE)options.inSampleSize*=2;
            source=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);if(source==null)return "";
            int edge=Math.min(source.getWidth(),source.getHeight()),side=Math.min(SIDE,edge);
            int left=(source.getWidth()-edge)/2,top=(source.getHeight()-edge)/2;
            square=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
            new Canvas(square).drawBitmap(source,new Rect(left,top,left+edge,top+edge),new Rect(0,0,side,side),new Paint(Paint.FILTER_BITMAP_FLAG));
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!square.compress(Bitmap.CompressFormat.WEBP_LOSSY,80,out))return "";
            return "data:image/webp;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
        }catch(RuntimeException|OutOfMemoryError unreadable){return "";}
        finally{if(source!=null)source.recycle();if(square!=null)square.recycle();}
    }
}
