package si.zya.grokwear;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reads a listAgents reply as it arrives and keeps only what the Bot list can use, so an account with
 * many Bots or custom Bot photos loads without the watch holding the whole reply. Each Bot photo
 * (avatarDataUrl, up to the service's 1 MB) is shrunk as soon as it has arrived, and shrunk photos are
 * kept while 1 MB of them remain. Other strings over 4 KB are kept only as message previews (up to 16 KB);
 * any other long string, which GrokCore.rosterRow would drop anyway, becomes "". JSON's quote and
 * backslash are single bytes that never occur inside a multibyte UTF-8 character, so the bytes are
 * scanned without decoding.
 */
final class RosterStream {
    private RosterStream(){}
    /** Turns one Bot photo data URL into the small one the watch keeps, or "". */
    interface Photos { String shrink(String dataUrl); }
    /** At most this much is downloaded, and at most this much is kept to parse. */
    static final int MAX_RAW=32*1024*1024,MAX_KEPT=8*1024*1024;
    static final int SHORT=4096,PREVIEW=16384,PHOTO_IN=1_500_000,PHOTOS=1024*1024;
    /** Shortest possible valid shrunk WebP data URL ("data:image/webp;base64," + minimal WebP header). */
    private static final int MIN_PHOTO_BYTES=32;

    /** Unsynchronized growable byte buffer: avoids per-byte monitor locks in ByteArrayOutputStream.write(int). */
    private static final class Bytes {
        byte[] buf;int count;
        Bytes(int initial){buf=new byte[initial];}
        void write(byte b){if(count==buf.length)buf=Arrays.copyOf(buf,buf.length<<1);buf[count++]=b;}
        void write(byte[] src,int off,int len){
            if(len<=0)return;
            int need=count+len;
            if(need>buf.length){int next=buf.length;while(next<need)next<<=1;buf=Arrays.copyOf(buf,next);}
            System.arraycopy(src,off,buf,count,len);count=need;
        }
        void reset(){count=0;}
        byte[] toByteArray(){return Arrays.copyOf(buf,count);}
        String utf8(){return new String(buf,0,count,StandardCharsets.UTF_8);}
        /** Decodes UTF-8, unescaping JSON's {@code \/} to {@code /} in one pass only when a backslash was seen. */
        String utf8Photo(boolean sawBackslash){
            if(!sawBackslash)return utf8();
            byte[] out=new byte[count];int w=0;
            for(int r=0;r<count;r++){
                if(buf[r]=='\\'&&r+1<count&&buf[r+1]=='/'){out[w++]='/';r++;}
                else out[w++]=buf[r];
            }
            return new String(out,0,w,StandardCharsets.UTF_8);
        }
    }

    /** The reply with photos shrunk and long unused strings emptied; raw[0] is set to the bytes downloaded. */
    static byte[] read(InputStream in,long[] raw,Photos photos)throws IOException{return read(in,raw,photos,MAX_RAW,MAX_KEPT);}
    static byte[] read(InputStream in,long[] raw,Photos photos,int maxRaw,int maxKept)throws IOException{
        Bytes out=new Bytes(16384),string=new Bytes(4096);
        byte[] block=new byte[16384];long total=0;int photoBytes=0,limit=0,n;
        // key: the member name the next value belongs to; last: the latest short string, a key if ':' follows.
        boolean inString=false,escaped=false,dropped=false,photo=false,sawBackslash=false,budgetFull=false;String key="",last="";
        while((n=in.read(block))!=-1){
            total+=n;raw[0]=total;if(total>maxRaw)throw new GrokVault.ResponseTooLarge("Bot list",maxRaw);
            int i=0;
            while(i<n){
                if(!inString){
                    byte c=block[i++];
                    if(c=='"'){
                        inString=true;escaped=false;sawBackslash=false;string.reset();
                        // Past the longest string that could be used (or once the photo budget is full), stop holding it.
                        photo="avatarDataUrl".equals(key);
                        dropped=photo&&(budgetFull||photoBytes+MIN_PHOTO_BYTES>PHOTOS);
                        limit=photo?PHOTO_IN:PREVIEW;
                        continue;
                    }
                    if(c==':')key=last;else if(c==','||c=='{'||c=='}'||c=='['||c==']')key="";
                    out.write(c);continue;
                }
                if(escaped){
                    byte c=block[i++];escaped=false;
                    if(!dropped){string.write(c);if(string.count>limit){dropped=true;string.reset();}}
                    continue;
                }
                // Bulk-scan straight runs of unescaped bytes inside a JSON string (the hot path for 150 KB photos).
                int runStart=i;
                while(i<n){byte b=block[i];if(b=='"'||b=='\\')break;i++;}
                int runLen=i-runStart;
                if(runLen>0&&!dropped){
                    if(string.count+runLen>limit){dropped=true;string.reset();}
                    else string.write(block,runStart,runLen);
                }
                if(i>=n)break;
                byte c=block[i++];
                if(c=='\\'){
                    escaped=true;sawBackslash=true;
                    if(!dropped){string.write(c);if(string.count>limit){dropped=true;string.reset();}}
                }else{ // c == '"'
                    inString=false;int size=string.count;
                    out.write((byte)'"');
                    if(dropped){}
                    // JSON may escape "/" as "\/", which base64 uses.
                    else if(photo){
                        String small=photos.shrink(string.utf8Photo(sawBackslash));
                        if(!small.isEmpty()&&small.length()<=PREVIEW){
                            if(photoBytes+small.length()<=PHOTOS){
                                byte[] smallBytes=small.getBytes(StandardCharsets.UTF_8);
                                out.write(smallBytes,0,smallBytes.length);photoBytes+=small.length();
                            }else budgetFull=true;
                        }
                    }else if(size<=SHORT||"lastMessagePreview".equals(key)&&size<=PREVIEW){
                        out.write(string.buf,0,size);
                    }
                    out.write((byte)'"');
                    last=!dropped&&size<=64?string.utf8():"";
                }
            }
            if(out.count>maxKept)throw new GrokVault.ResponseTooLarge("Bot list kept",maxKept);
        }
        // Cut off mid-string: pass on what arrived, so parsing fails as it would have before.
        if(inString){out.write((byte)'"');if(!dropped)out.write(string.buf,0,string.count);}
        return out.toByteArray();
    }
}
