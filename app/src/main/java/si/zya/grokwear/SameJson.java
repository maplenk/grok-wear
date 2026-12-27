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
    /**
     * Deep-copies a parsed JSONObject without serializing and re-parsing it. Strings, numbers, booleans and
     * JSONObject.NULL are immutable, so photos and message text are shared by reference while every container is new.
     */
    static JSONObject copy(JSONObject source)throws Exception {
        if(source==null)return null;
        JSONObject out=new JSONObject();
        for(Iterator<String> keys=source.keys();keys.hasNext();){
            String key=keys.next();
            out.put(key,copyValue(source.opt(key)));
        }
        return out;
    }
    /** Deep-copies a parsed JSONArray without serializing and re-parsing it. */
    static JSONArray copy(JSONArray source)throws Exception {
        if(source==null)return null;
        JSONArray out=new JSONArray();
        for(int i=0;i<source.length();i++)out.put(copyValue(source.opt(i)));
        return out;
    }
    private static Object copyValue(Object value)throws Exception {
        if(value==null||value==JSONObject.NULL||value instanceof String||value instanceof Boolean||value instanceof Number)return value;
        if(value instanceof JSONObject)return copy((JSONObject)value);
        if(value instanceof JSONArray)return copy((JSONArray)value);
        return value;
    }
    /** Approximate serialized JSON character count without allocating a String, for memory budgeting. */
    static int charBudget(Object value){
        if(value==null||value==JSONObject.NULL)return 4;
        if(value instanceof String)return ((String)value).length()+2;
        if(value instanceof Boolean)return ((Boolean)value)?4:5;
        if(value instanceof Number)return 12;
        if(value instanceof JSONObject){
            JSONObject o=(JSONObject)value;int total=2;
            for(Iterator<String> keys=o.keys();keys.hasNext();){
                String key=keys.next();
                total+=key.length()+4+charBudget(o.opt(key));
            }
            return total;
        }
        if(value instanceof JSONArray){
            JSONArray a=(JSONArray)value;int total=2;
            for(int i=0;i<a.length();i++)total+=1+charBudget(a.opt(i));
            return total;
        }
        return 16;
    }
}
