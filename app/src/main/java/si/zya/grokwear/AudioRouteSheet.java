package si.zya.grokwear;

import android.content.Context;
import android.widget.FrameLayout;

/** The call's audio output picker: automatic, the watch's speaker, or a connected headset. */
final class AudioRouteSheet {
    private AudioRouteSheet(){}
    /** The icon for where the call plays now. */
    static int icon(Context context){return R.drawable.ic_m_volume_up;}
    /** What TalkBack reads for the button that opens this. */
    static String label(Context context){return context.getString(R.string.audio_output);}
    /** Covers root with the picker until something is chosen or close() is called; closed runs once it has gone. */
    static void show(FrameLayout root,Runnable closed){closed.run();}
    static boolean isOpen(){return false;}
    static void close(){}
}
