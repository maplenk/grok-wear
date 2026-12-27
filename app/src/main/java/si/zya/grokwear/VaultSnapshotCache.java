package si.zya.grokwear;

import org.json.JSONObject;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded process memory only. Immutable JSON snapshots never share caller-owned objects. */
final class VaultSnapshotCache {
    interface Version { String current()throws Exception; }
    interface Reader { JSONObject load()throws Exception; }
    interface Writer { Saved persist()throws Exception; }
    interface Projector<T> { T project(JSONObject snapshot)throws Exception; }
    static final class Saved {
        final String version;
        final int length;
        String json;
        JSONObject snapshot;
        Map<String,Object> projections;
        Saved(String version,String json){this.version=version;this.json=json;this.length=json.length();}
        Saved(String version,int length,JSONObject snapshot){this.version=version;this.length=length;this.snapshot=snapshot;}
        JSONObject parsed()throws Exception {
            if(snapshot==null){snapshot=new JSONObject(json);json=null;}
            return snapshot;
        }
        JSONObject copy()throws Exception {return SameJson.copy(parsed());}
    }
    private final int maxEntries,maxCharacters;
    private int characters;
    private final LinkedHashMap<String,Saved> entries=new LinkedHashMap<>(4,.75f,true);
    VaultSnapshotCache(int maxEntries,int maxCharacters){this.maxEntries=maxEntries;this.maxCharacters=maxCharacters;}
    synchronized JSONObject read(String key,Version version,Reader reader)throws Exception {
        String before=version.current();Saved cached=entries.get(key);
        if(before!=null&&cached!=null&&before.equals(cached.version))return cached.copy();
        invalidate(key);
        JSONObject value=reader.load();String after=version.current();
        // AtomicFile recovery or an external replacement may change the files while loading.
        // Return the authenticated read, but do not associate it with a different file version.
        if(before!=null&&before.equals(after)){
            int len=SameJson.charBudget(value);
            if(len<=maxCharacters&&maxEntries>=1)publish(key,new Saved(after,len,SameJson.copy(value)));
        }else invalidate(key);
        return value;
    }
    /**
     * Reads a caller-immutable derived projection tied to the exact verified file version. Automatically
     * invalidated on write, failure, unlink, or external file replacement.
     */
    @SuppressWarnings("unchecked")
    synchronized <T> T readProjection(String key,Version version,Reader reader,String projectionKey,Projector<T> projector)throws Exception {
        String before=version.current();Saved cached=entries.get(key);
        if(before!=null&&cached!=null&&before.equals(cached.version)){
            if(cached.projections!=null&&cached.projections.containsKey(projectionKey))return (T)cached.projections.get(projectionKey);
            T projected=projector.project(cached.parsed());
            if(cached.projections==null)cached.projections=new HashMap<>(2);
            cached.projections.put(projectionKey,projected);
            return projected;
        }
        invalidate(key);
        JSONObject value=reader.load();String after=version.current();
        T projected=projector.project(value);
        if(before!=null&&before.equals(after)){
            int len=SameJson.charBudget(value);
            if(len<=maxCharacters&&maxEntries>=1){
                Saved saved=new Saved(after,len,SameJson.copy(value));
                saved.projections=new HashMap<>(2);
                saved.projections.put(projectionKey,projected);
                publish(key,saved);
            }
        }else invalidate(key);
        return projected;
    }
    synchronized void replace(String key,Writer writer)throws Exception {
        invalidate(key);boolean complete=false;
        try{Saved saved=writer.persist();if(saved!=null&&saved.version!=null)publish(key,saved);complete=true;}
        finally{if(!complete)invalidate(key);}
    }
    synchronized void invalidate(String key){Saved old=entries.remove(key);if(old!=null)characters-=old.length;}
    private void publish(String key,Saved saved){
        invalidate(key);
        if(saved.length>maxCharacters||maxEntries<1)return;
        entries.put(key,saved);characters+=saved.length;
        while(entries.size()>maxEntries||characters>maxCharacters){Map.Entry<String,Saved> oldest=entries.entrySet().iterator().next();invalidate(oldest.getKey());}
    }
}
