package si.zya.grokwear;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import androidx.core.graphics.PathParser;
import org.json.*;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Cached shipped avatar outlines and eye expressions, sampled with original motion keyframes. */
public final class BotAvatarView extends View {
    /** Fixed shape outline and painted accents, shared across all expressions of the same shape. */
    private static final class ShapeBody {
        final Path body;final Path[] painted;final int[] paints;final int fill;
        ShapeBody(Path body,Path[] painted,int[] paints,int fill){this.body=body;this.painted=painted;this.paints=paints;this.fill=fill;}
    }
    /** One expression's eyes, precomputed bounds, and squared safe translation distance inside the body outline. */
    private static final class EyeSet {
        final Path[] eyes;final RectF[] bounds;final float safeShiftSq;
        EyeSet(Path[] eyes,RectF[] bounds,float safeShift){this.eyes=eyes;this.bounds=bounds;this.safeShiftSq=safeShift*safeShift;}
    }
    private static final class Designs {
        final AvatarBinary binary;
        final JSONObject fallbackJson;
        final Map<String,ShapeBody> bodies=new HashMap<>();
        final Map<String,EyeSet> eyes=new HashMap<>();
        final Map<String,AvatarMotion> motion;
        final Map<String,Integer> colors;
        final Map<String,Integer> themeDark;
        final int blackDark;

        Designs(Context context)throws Exception {
            AvatarBinary bin=null;
            try(InputStream stream=context.getAssets().open(AvatarBinary.ASSET)){
                bin=new AvatarBinary(GrokVault.readBounded(stream,1024*1024));
            }catch(Exception unavailable){bin=null;}
            if(bin!=null){
                binary=bin;fallbackJson=null;motion=bin.motion;colors=bin.colors;themeDark=bin.themeDark;
                Integer bd=themeDark.get("black");blackDark=bd==null?0xffffffff:bd;
                return;
            }
            binary=null;
            try(InputStream stream=context.getAssets().open("bot-avatar.json")){fallbackJson=new JSONObject(new String(GrokVault.readBounded(stream,1024*1024),StandardCharsets.UTF_8));}
            colors=new HashMap<>();themeDark=new HashMap<>();motion=new HashMap<>();
            JSONArray palette=fallbackJson.getJSONArray("palette");for(int i=0;i<palette.length();i++){JSONObject color=palette.getJSONObject(i);colors.put(color.getString("id"),Color.parseColor(AvatarPolicy.colorHex(color.getString("value"))));}
            JSONObject themes=fallbackJson.getJSONObject("themeColors");java.util.Iterator<String> tk=themes.keys();
            while(tk.hasNext()){String key=tk.next();themeDark.put(key,Color.parseColor(AvatarPolicy.colorHex(themes.getJSONObject(key).getString("dark"))));}
            Integer bd=themeDark.get("black");blackDark=bd==null?0xffffffff:bd;
            JSONArray clips=fallbackJson.getJSONObject("timings").getJSONArray("clips");for(int i=0;i<clips.length();i++){JSONObject clip=clips.getJSONObject(i);motion.put(clip.getString("name"),new AvatarMotion(clip));}
        }
        boolean hasShape(String shape){return binary!=null?binary.shapes.containsKey(shape):fallbackJson.optJSONObject("shapes").has(shape);}
        synchronized ShapeBody body(String shape)throws Exception {
            ShapeBody cached=bodies.get(shape);if(cached!=null)return cached;
            ShapeBody created;
            if(binary!=null){
                AvatarBinary.ShapeIndex idx=binary.shapes.get(shape);
                if(idx==null)throw new IllegalArgumentException("Unknown shape: "+shape);
                ByteBuffer bb=binary.bodySlice(shape);
                Path bodyPath=readPath(bb);
                int pc=bb.getShort()&0xffff;
                Path[] painted=new Path[pc];int[] paints=new int[pc];
                for(int i=0;i<pc;i++){paints[i]=bb.getInt();painted[i]=readPath(bb);}
                created=new ShapeBody(bodyPath,painted,paints,idx.fill);
            }else{
                JSONObject s=fallbackJson.getJSONObject("shapes").getJSONObject(shape);
                Path bodyPath=PathParser.createPathFromPathData(s.getString("body"));
                int fill=s.has("fill")?Color.parseColor(s.getString("fill")):0;
                JSONArray parts=s.optJSONArray("painted");Path[] painted=new Path[parts==null?0:parts.length()];int[] paints=new int[painted.length];
                for(int i=0;i<painted.length;i++){JSONObject part=parts.getJSONObject(i);painted[i]=PathParser.createPathFromPathData(part.getString("d"));paints[i]=Color.parseColor(AvatarPolicy.colorHex(part.getString("fill")));}
                created=new ShapeBody(bodyPath,painted,paints,fill);
            }
            bodies.put(shape,created);return created;
        }
        synchronized EyeSet eyeSet(String shape,String expression)throws Exception {
            String key=shape+":"+expression;
            EyeSet cached=eyes.get(key);if(cached!=null)return cached;
            EyeSet created;
            if(binary!=null){
                ByteBuffer bb=binary.eyesSlice(shape,expression);
                int ec=bb.getShort()&0xffff;
                Path[] ep=new Path[ec];RectF[] bounds=new RectF[ec];
                for(int i=0;i<ec;i++){ep[i]=readPath(bb);bounds[i]=new RectF();ep[i].computeBounds(bounds[i],true);}
                created=new EyeSet(ep,bounds,binary.safeShift(shape,expression));
            }else{
                JSONArray paths=fallbackJson.getJSONObject("shapes").getJSONObject(shape).getJSONObject("eyes").getJSONArray(expression);
                Path[] ep=new Path[paths.length()];RectF[] bounds=new RectF[ep.length];
                for(int i=0;i<ep.length;i++){ep[i]=PathParser.createPathFromPathData(paths.getString(i));bounds[i]=new RectF();ep[i].computeBounds(bounds[i],true);}
                created=new EyeSet(ep,bounds,0f);
            }
            eyes.put(key,created);return created;
        }
        private static Path readPath(ByteBuffer bb){
            final Path path=new Path();
            AvatarBinary.readPath(bb,new AvatarBinary.PathSink(){
                @Override public void moveTo(float x,float y){path.moveTo(x,y);}
                @Override public void lineTo(float x,float y){path.lineTo(x,y);}
                @Override public void close(){path.close();}
            });
            return path;
        }
    }
    private static volatile Designs shared;
    private static Designs designs(Context context)throws Exception {
        Designs d=shared;
        if(d!=null)return d;
        synchronized(BotAvatarView.class){if(shared==null)shared=new Designs(context.getApplicationContext()==null?context:context.getApplicationContext());return shared;}
    }
    /** Reads the precompiled binary face designs off the main thread, so the first screen with a face doesn't wait for them. */
    static void preload(Context context){
        if(shared!=null)return;
        Context app=context.getApplicationContext()==null?context:context.getApplicationContext();
        Thread reader=new Thread(()->{try{designs(app);}catch(Exception invalid){/* the first face tries again and says so */}},"grokwear-faces");
        reader.setDaemon(true);reader.start();
    }
    /** Each avatar colour's dark-theme screen accents (ARGB ints), from the same binary designs the faces use. */
    static Map<String,Integer> themeColors(Context context)throws Exception{return designs(context).themeDark;}
    /** Dark-theme accent colour for a Bot colour token, reusing the shared binary avatar header (never re-reading assets). */
    static int themeColor(Context context,String token,int fallback){
        if(token==null||token.isEmpty())return fallback;
        try{Integer c=designs(context).themeDark.get(token);return c==null?fallback:c;}catch(Exception ignored){return fallback;}
    }
    /**
     * Decoded photos by data URL, shared by every face. The screen is rebuilt on each render, so without this every
     * render of the Bot list decoded every photo again on the main thread. 4 MB holds about 40 photos at
     * PhotoShrink's 160 px. Bitmaps here may be on screen in another view, so they're never recycled: an evicted one
     * is freed once no view draws it.
     */
    static final int PHOTO_CACHE_BYTES=4*1024*1024;
    private static final android.util.LruCache<String,Bitmap> PHOTOS=new android.util.LruCache<String,Bitmap>(PHOTO_CACHE_BYTES){
        // From the dimensions, which a bitmap keeps even if recycled: LruCache needs the same size back on removal.
        @Override protected int sizeOf(String key,Bitmap bitmap){return bitmap.getWidth()*bitmap.getHeight()*4+key.length()*2;}
    };

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Rect visibleRect=new Rect();private final RectF ring=new RectF();
    private Designs designs;private ShapeBody body;private EyeSet eyes;private AvatarMotion motion;
    private Bitmap photo;private BitmapShader photoShader;private String photoDataUrl;
    private final Matrix photoMatrix=new Matrix();
    private boolean playing,attached,scheduled,reduced,preview;private String state="idle",shape="blob",name="",color="";
    private double frozenTime;
    /** Which Bot this face stands for, so a rebuilt screen can match it to the one it replaces. */
    String botKey;
    // Full-screen call face: the shipped clips at their own scale, with the Bot's voice level nudging the body.
    private boolean lively,bridging;private float fill=.76f,level,shownLevel;private String baseMood="neutral",liveMood;private EyeSet liveEyes;
    /** grow, squash x, squash y, hop x, hop y, pitch, yaw, roll: the last drawn pose, so a new clip eases in from it. */
    private final float[] pose={1,1,1,0,0,0,0,0},from=new float[8];
    static final double REST_SCALE=.6,BRIDGE=.35;private static final double[] EASE={.42,0,.58,1};static final float HOP=40,TURN=9;
    /**
     * Vsync pacing on 60 Hz (16.67 ms) panels: postOnAnimationDelayed waits the delay AND then until the next vsync,
     * so 33 ms overshoots the 2nd vsync (33.3 ms) and drops to 20 fps. 24 ms lands cleanly on 30 fps; 42 ms on 20 fps.
     */
    private static final long LIVELY_DELAY_MS=24,IDLE_DELAY_MS=42;
    private int ink=0xffececec;private long epoch=SystemClock.uptimeMillis();
    // One more draw after the idle budget lands the face on its rest pose.
    private final Runnable frame=()->{scheduled=false;invalidate();};
    /** Idle faces breathe and blink briefly, then rest: a list of idle Bots must not redraw forever. */
    static final long IDLE_MOTION_MS=6000;
    private boolean idleSettled(){return state.equals("idle")&&SystemClock.uptimeMillis()-epoch>=IDLE_MOTION_MS;}
    public BotAvatarView(Context context){this(context,false);}
    BotAvatarView(Context context,boolean deferRefresh){super(context);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        try{designs=designs(context);if(!deferRefresh)refresh();}catch(Exception invalid){setContentDescription("Bot face unavailable");}
    }
    /** Configures all Bot properties in one pass so view creation refreshes once instead of 4-5 times. */
    void configure(boolean isPreview,String botName,String avatarShape,String avatarColor,String photoUrl){
        preview=isPreview;
        String nextName=botName==null?"":botName;
        if(!nextName.equals(name)){releasePhoto();photoDataUrl=null;}
        name=nextName;
        if(preview){String[] look=previewLook(name);shape=look[0];color=look[1];}
        else if(designs!=null&&avatarShape!=null&&!avatarShape.isEmpty()){
            shape=designs.hasShape(avatarShape)?avatarShape:"blob";
            color=avatarColor!=null&&designs.colors.containsKey(avatarColor)?avatarColor:"";
        }else{shape="blob";color="";}
        if(!preview&&photoUrl!=null&&!photoUrl.isEmpty()){
            if(!photoUrl.equals(photoDataUrl)||photo==null){
                releasePhoto();photoDataUrl=null;
                Bitmap decoded=cachedPhoto(photoUrl);
                if(decoded!=null)bindPhoto(photoUrl,decoded);
            }
        }
        refresh();
    }
    /** Bounded inline image only; never opens URLs or accepts SVG. Call on the UI thread. */
    public boolean setPhotoDataUrl(String value){
        if(value!=null&&value.equals(photoDataUrl)&&photo!=null)return true;
        releasePhoto();photoDataUrl=null;
        Bitmap decoded=cachedPhoto(value);if(decoded==null){refresh();return false;}
        bindPhoto(value,decoded);refresh();return true;
    }
    private void bindPhoto(String value,Bitmap decoded){
        photo=decoded;photoDataUrl=value;
        photoShader=new BitmapShader(photo,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        float zoom=100f/Math.min(photo.getWidth(),photo.getHeight());
        photoMatrix.setScale(zoom,zoom);
        photoMatrix.postTranslate((100-photo.getWidth()*zoom)/2,(100-photo.getHeight()*zoom)/2);
        photoShader.setLocalMatrix(photoMatrix);
    }
    /** Pre-decodes roster photos off the UI thread so list rendering hits PHOTOS without main-thread WebP decode. */
    static void preloadPhotos(JSONArray bots){
        if(bots==null)return;
        for(int i=0,n=Math.min(bots.length(),40);i<n;i++){
            JSONObject b=bots.optJSONObject(i);
            if(b==null||!b.has("avatarDataUrl"))continue;
            String url=b.optString("avatarDataUrl","");
            if(!url.isEmpty())cachedPhoto(url);
        }
    }
    /** The photo for this data URL, decoded once and then shared; null when it isn't a photo decodePhoto accepts. */
    static Bitmap cachedPhoto(String value){
        if(value==null)return null;
        Bitmap hit=PHOTOS.get(value);if(hit!=null&&!hit.isRecycled())return hit;
        Bitmap decoded=decodePhoto(value);if(decoded!=null)PHOTOS.put(value,decoded);return decoded;
    }
    /** Sign-out: the previous account's photos leave memory with the rest of its data. */
    static void forgetPhotos(){PHOTOS.evictAll();}
    /** Memory pressure / backgrounded UI: release cached photo bitmaps; visible views retain their own reference until detached. */
    static void trimPhotos(){PHOTOS.evictAll();}
    /** Tests: bytes the cache holds now. */
    static int cachedPhotoBytes(){return PHOTOS.size();}
    static Bitmap decodePhoto(String value){
        if(value==null||value.length()>65536)return null;
        String mime;int comma=value.indexOf(',');if(comma<0)return null;
        String header=value.substring(0,comma);
        if(header.equals("data:image/png;base64"))mime="image/png";
        else if(header.equals("data:image/jpeg;base64"))mime="image/jpeg";
        else if(header.equals("data:image/webp;base64"))mime="image/webp";else return null;
        String encoded=value.substring(comma+1);if(encoded.isEmpty())return null;
        byte[] bytes=null;try{
            bytes=android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP);if(bytes.length>49152)return null;
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
            if(bounds.outWidth<1||bounds.outHeight<1||bounds.outWidth>4096||bounds.outHeight>4096||!mime.equals(bounds.outMimeType))return null;
            BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            options.inSampleSize=1;while((bounds.outWidth+options.inSampleSize-1)/options.inSampleSize>256||(bounds.outHeight+options.inSampleSize-1)/options.inSampleSize>256)options.inSampleSize*=2;
            Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(bitmap!=null&&(bitmap.getWidth()>256||bitmap.getHeight()>256)){bitmap.recycle();return null;}return bitmap;
        }catch(IllegalArgumentException invalid){return null;}finally{if(bytes!=null)java.util.Arrays.fill(bytes,(byte)0);}
    }
    /** Drops this view's hold on its photo. The bitmap is shared through PHOTOS, so it isn't recycled here. */
    private void releasePhoto(){photoShader=null;photo=null;}
    public void setPreview(boolean value){preview=value;setBotName(name);}
    public void setBotName(String value){String next=value==null?"":value;if(!next.equals(name)){releasePhoto();photoDataUrl=null;}name=next;if(preview){String[] look=previewLook(name);shape=look[0];color=look[1];}else{shape="blob";color="";}refresh();}
    /** Debug preview looks for the synthetic demo Bots. */
    static String[] previewLook(String name){switch(name==null?"":name){
        case "Research Bot":return new String[]{"cloud","orange"};case "Travel Bot":return new String[]{"teardrop","blue"};case "Inbox Bot":return new String[]{"squircle","violet"};
        case "Release Bot":return new String[]{"wedge","cyan"};case "Notes Bot":return new String[]{"pebble","green"};case "Fitness Bot":return new String[]{"heart","red"};
        case "Budget Bot":return new String[]{"hex","yellow"};case "Reading Bot":return new String[]{"pumpkin","orange"};case "Garden Bot":return new String[]{"leaf","green"};
        case "Music Bot":return new String[]{"star","violet"};case "Recipe Bot":return new String[]{"egg","brown"};default:return new String[]{"blob","blue"};}}
    /** Only call for avatarShape/avatarColor metadata already supplied by the account schema. */
    public void setAvatar(String shape,String color){if(designs==null)return;this.shape=designs.hasShape(shape)?shape:"blob";this.color=designs.colors.containsKey(color)?color:"";refresh();}
    /** Adds this Bot's outline and resting eyes to the paths, in the artwork's 100 units. A photo is a circle. */
    void outline(Path body,Path eyes){
        if(this.body==null||this.eyes==null||photo!=null){body.addCircle(50,50,46,Path.Direction.CW);return;}
        body.addPath(this.body.body);EyeSet rest=this.eyes;try{rest=designs.eyeSet(shape,"neutral");}catch(Exception missing){}
        for(Path eye:rest.eyes)eyes.addPath(eye);
    }
    /** Audio meters belong to WaveformView; unchanged state never schedules a redraw. */
    public void state(String value,int unusedAccent,float level){this.level=Math.max(0,Math.min(1,level));String next=AvatarPolicy.state(value);if(next.equals(state))return;
        if(lively){System.arraycopy(pose,0,from,0,pose.length);bridging=true;}
        state=next;epoch=SystemClock.uptimeMillis();frozenTime=0;refresh();}
    /** The face fills this share of the view and plays the original clips; list-sized faces keep the lighter motion. */
    public void setLively(boolean value,float share){lively=value;fill=share;bridging=false;if(value)epoch=SystemClock.uptimeMillis();updateSchedule();}
    public void running(boolean value){if(playing==value)return;if(!value)frozenTime=(SystemClock.uptimeMillis()-epoch)/1000.0;else epoch=SystemClock.uptimeMillis()-(long)(frozenTime*1000);playing=value;updateSchedule();}
    /** Seconds into this list-sized face's idle motion, for the face that replaces it; -1 when it isn't idle. */
    double idleSeconds(){return lively||!state.equals("idle")?-1:playing?(SystemClock.uptimeMillis()-epoch)/1000.0:frozenTime;}
    /**
     * Takes over from the face this Bot had before the screen was rebuilt, so a face that has settled stays at rest:
     * otherwise every change to any Bot's row set the whole list blinking again. Call before state() and running().
     */
    void continueIdle(double seconds){if(seconds>=0&&!lively&&state.equals("idle"))frozenTime=seconds;}
    /** Coming back to the app: idle faces breathe and blink again, as on a fresh screen. */
    void greet(){if(!lively&&state.equals("idle")){frozenTime=0;epoch=SystemClock.uptimeMillis();}}
    public void setReducedMotion(boolean value){reduced=value;updateSchedule();}
    boolean animationScheduled(){return scheduled;}
    private boolean canAnimate(){boolean live=body!=null&&eyes!=null&&playing&&attached&&!reduced&&ValueAnimator.areAnimatorsEnabled()&&getWindowVisibility()==VISIBLE&&isShown()&&getGlobalVisibleRect(visibleRect);
        if(lively)return live&&motion!=null&&(liveLoops()||(SystemClock.uptimeMillis()-epoch)/1000.0<motion.duration);
        return live&&(photo==null||state.equals("thinking"))&&BotAppearance.loops(state)&&!idleSettled();}
    // Happy and sad play once and hold; every other call state keeps moving.
    private boolean liveLoops(){return !state.equals("happy")&&!state.equals("sad");}
    private void updateSchedule(){if(frame!=null)removeCallbacks(frame);scheduled=false;invalidate();}
    private void refresh(){if(designs==null)return;try{baseMood=state.equals("hearing")?"calm":AvatarPolicy.expression(state);
        body=designs.body(shape);eyes=designs.eyeSet(shape,baseMood);liveMood=null;liveEyes=null;
        motion=designs.motion.get(AvatarPolicy.clip(state));
        ink=designs.colors.containsKey(color)?designs.colors.get(color):0xffececec;if(color.equals("black"))ink=designs.blackDark;if(body.fill!=0)ink=body.fill;
        setContentDescription("Bot face: "+state+(color.isEmpty()?". Placeholder avatar":"")+(name.isEmpty()?"":" for "+name)+(photo==null?"":". Photo avatar"));}catch(Exception invalid){body=null;eyes=null;setContentDescription("Bot face unavailable");}invalidate();}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();attached=true;if(photo==null&&photoDataUrl!=null){String retained=photoDataUrl;photoDataUrl=null;setPhotoDataUrl(retained);}updateSchedule();}
    @Override protected void onDetachedFromWindow(){attached=false;removeCallbacks(frame);scheduled=false;releasePhoto();super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);updateSchedule();}
    @Override protected void onVisibilityChanged(View view,int visibility){super.onVisibilityChanged(view,visibility);if(frame!=null)updateSchedule();}
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(body==null||eyes==null)return;
        boolean moving=canAnimate(),reduce=reduced||!ValueAnimator.areAnimatorsEnabled();
        double time=reduce||(!lively&&idleSettled())?0:playing?(SystemClock.uptimeMillis()-epoch)/1000.0:frozenTime;
        float side=Math.min(getWidth(),getHeight()),cx=getWidth()/2f,cy=getHeight()/2f;
        if(lively&&motion!=null){drawLively(canvas,time,reduce,side,cx,cy);if(moving&&!scheduled){scheduled=true;postOnAnimationDelayed(frame,LIVELY_DELAY_MS);}return;}
        boolean thinking=state.equals("thinking");
        float scale=side*.76f/100;
        canvas.save();canvas.translate(cx,cy);canvas.scale(scale,scale);canvas.translate(-50,-50);
        paint.setStyle(Paint.Style.FILL);paint.setColor(ink);paint.setAlpha(255);
        // Thinking is a complete replacement, including on the first frame and when paused.
        // Blending opaque black eyes with the shrinking body left a muddy half-face here.
        if(!thinking){
            canvas.save();float bodyScale=reduce||photo!=null?1:BotAppearance.breathe(state,time);
            canvas.scale(bodyScale,bodyScale,50,50);canvas.translate(0,reduce||photo!=null?0:BotAppearance.bob(state,time));
            if(photo!=null){paint.setShader(photoShader);canvas.drawCircle(50,50,50,paint);paint.setShader(null);}
            else{canvas.drawPath(body.body,paint);for(int i=0;i<body.painted.length;i++){paint.setColor(body.paints[i]);canvas.drawPath(body.painted[i],paint);}}
            if(photo==null){
                float gaze=reduce?0:BotAppearance.gaze(state,time);double blink=reduce?0:BotAppearance.blink(state,time);
                paint.setColor(Color.BLACK);canvas.save();canvas.translate(gaze,0);
                for(int i=0;i<eyes.eyes.length;i++){canvas.save();RectF bounds=eyes.bounds[i];canvas.scale(1,(float)Math.max(.08,1-blink),bounds.centerX(),bounds.centerY());canvas.drawPath(eyes.eyes[i],paint);canvas.restore();}
                canvas.restore();
            }
            canvas.restore();
        }
        else{for(int i=0;i<3;i++)canvas.drawCircle(24+i*26,50+(reduce?0:BotAppearance.dotY(time,i)),8,paint);}
        canvas.restore();paint.setAlpha(255);
        if(moving&&!scheduled){scheduled=true;postOnAnimationDelayed(frame,IDLE_DELAY_MS);}
    }
    /**
     * The clips are three.js tracks: rotation is degrees about x, y and z. A flat face fakes the turn by sliding and
     * foreshortening its eyes, clipped to the body so eyes turning past the edge go round the back.
     */
    private void drawLively(Canvas canvas,double time,boolean still,float side,float cx,float cy){
        AvatarMotion m=motion;double t=liveLoops()?time%m.duration:Math.min(time,m.duration);
        if(still){pose[0]=1;pose[1]=1;pose[2]=1;for(int i=3;i<8;i++)pose[i]=0;}
        else{pose[0]=(float)(m.scale.at(t,0,REST_SCALE)/REST_SCALE);pose[1]=(float)m.squash.at(t,0,1);pose[2]=(float)m.squash.at(t,1,1);
            pose[3]=(float)m.position.at(t,0,0)*HOP;pose[4]=-(float)m.position.at(t,1,0)*HOP;for(int i=0;i<3;i++)pose[5+i]=(float)m.rotation.at(t,i,0);
            // The source bridges clips rather than cutting, so a state change eases in from wherever the Bot was.
            if(bridging&&time<BRIDGE){float k=(float)AvatarMotion.bezier(time/BRIDGE,EASE);for(int i=0;i<8;i++)pose[i]=from[i]+(pose[i]-from[i])*k;}
            if(state.equals("speaking")){shownLevel+=(level-shownLevel)*.35f;pose[2]*=1+shownLevel*.07f;pose[1]*=1-shownLevel*.035f;}else shownLevel=0;}
        float grow=pose[0];double pitch=Math.toRadians(pose[5]),yaw=Math.toRadians(pose[6]);
        canvas.save();canvas.translate(cx,cy);float unit=side*fill/100;canvas.scale(unit,unit);canvas.translate(-50,-50);
        // A soft floor shadow keeps hops readable on the black screen; it narrows as the Bot rises.
        float lift=Math.max(0,-pose[4]),floor=50+46*grow,half=30*grow*Math.max(.55f,1-lift/40);
        paint.setStyle(Paint.Style.FILL);paint.setColor(ink);paint.setAlpha(still?0:(int)(40*Math.max(.35f,1-lift/30)));ring.set(50-half,floor+2,50+half,floor+6);canvas.drawOval(ring,paint);paint.setAlpha(255);
        canvas.translate(pose[3],pose[4]);canvas.scale(grow,grow,50,50);canvas.scale(pose[1],pose[2],50,96);canvas.rotate(-pose[7],50,50);
        if(photo!=null){paint.setShader(photoShader);canvas.drawCircle(50,50,50,paint);paint.setShader(null);canvas.restore();return;}
        canvas.drawPath(body.body,paint);for(int i=0;i<body.painted.length;i++){paint.setColor(body.paints[i]);canvas.drawPath(body.painted[i],paint);}
        String mood=still?baseMood:m.mood(t,baseMood);
        if(!mood.equals(liveMood)){liveMood=mood;try{liveEyes=designs.eyeSet(shape,mood);}catch(Exception missing){liveEyes=eyes;}}
        double lids=still?0:Math.max(m.blink(t),m.moodLids(t));if(!still&&bridging&&time<AvatarMotion.MOOD_HALF)lids=Math.max(lids,1-time/AvatarMotion.MOOD_HALF);
        float ex=(float)Math.sin(yaw)*TURN,ey=(float)Math.sin(pitch)*TURN,fx=(float)Math.cos(yaw),fy=(float)(Math.cos(pitch)*Math.max(.08,1-lids));
        // Skip the expensive non-convex body clipPath when every shifted eye vertex stays strictly inside the body outline.
        if(fx<0||ex*ex+ey*ey>liveEyes.safeShiftSq)canvas.clipPath(body.body);
        paint.setColor(Color.BLACK);
        for(int i=0;i<liveEyes.eyes.length;i++){RectF b=liveEyes.bounds[i];canvas.save();canvas.translate(ex,ey);canvas.scale(fx,fy,b.centerX(),b.centerY());canvas.drawPath(liveEyes.eyes[i],paint);canvas.restore();}
        canvas.restore();
    }
}
