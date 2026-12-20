package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Iterator;

/**
 * Whether two parsed JSON values hold the same data, without serializing them. The Bot list compares each fresh
 * roster with the one on screen on the main thread, and toString() on both copied and escaped every photo, about
 * 2 MB at most, just to compare. Key order is ignored; numbers compare by value, so 3, 3L and 3.0 are the same.
 */
final class SameJson {
    private SameJson(){}
    static boolean same(Object a,Object b){
        if(a==b)return true;if(a==null||b==null)return false;
        if(a instanceof JSONObject&&b instanceof JSONObject){
            JSONObject x=(JSONObject)a,y=(JSONObject)b;if(x.length()!=y.length())return false;
            for(Iterator<String> keys=x.keys();keys.hasNext();){String key=keys.next();if(!y.has(key)||!same(x.opt(key),y.opt(key)))return false;}
            return true;
        }
        if(a instanceof JSONArray&&b instanceof JSONArray){
            JSONArray x=(JSONArray)a,y=(JSONArray)b;if(x.length()!=y.length())return false;
            for(int i=0;i<x.length();i++)if(!same(x.opt(i),y.opt(i)))return false;
            return true;
        }
        if(a instanceof Number&&b instanceof Number){
            try{return JSONObject.numberToString((Number)a).equals(JSONObject.numberToString((Number)b));}catch(Exception notFinite){return false;}
        }
        return a.equals(b);
    }
}
