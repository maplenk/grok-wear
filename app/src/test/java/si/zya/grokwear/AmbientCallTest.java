package si.zya.grokwear;

import org.junit.Test;
import static org.junit.Assert.*;

public class AmbientCallTest {
    @Test public void theCallsOwnStatusComesBeforeMuted(){
        assertEquals(AmbientCall.Line.IN_CALL,AmbientCall.line("",false));
        assertEquals(AmbientCall.Line.MUTED,AmbientCall.line("",true));
        assertEquals(AmbientCall.Line.STATUS,AmbientCall.line("Reconnecting…",true));
        assertEquals(AmbientCall.Line.STATUS,AmbientCall.line("Calling…",false));
    }
}
