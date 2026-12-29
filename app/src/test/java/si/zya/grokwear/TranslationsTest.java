package si.zya.grokwear;

import static org.junit.Assert.*;
import java.io.File;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.*;

/** Every res/values-xx folder against the English. A translation may leave text out, but what it has must fit the app. */
public class TranslationsTest {
    private static final Pattern SLOT=Pattern.compile("%(?:\\d+\\$)?[a-z]");
    private static File res(){File file=new File("src/main/res");return file.exists()?file:new File("app/src/main/res");}
    /** "name" for a string, "name/quantity" for a plural and "name#" for an array, each with its texts. */
    private static Map<String,List<String>> read(File folder)throws Exception {
        Map<String,List<String>> all=new LinkedHashMap<>();
        for(File file:Objects.requireNonNull(folder.listFiles((dir,name)->name.endsWith(".xml")))){
            NodeList entries=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getDocumentElement().getChildNodes();
            for(int i=0;i<entries.getLength();i++){if(!(entries.item(i) instanceof Element))continue;
                Element entry=(Element)entries.item(i);String name=entry.getAttribute("name");
                if(entry.getTagName().equals("string"))all.put(name,Collections.singletonList(entry.getTextContent()));
                NodeList items=entry.getElementsByTagName("item");
                for(int j=0;j<items.getLength();j++){Element item=(Element)items.item(j);
                    all.computeIfAbsent(entry.getTagName().equals("plurals")?name+"/"+item.getAttribute("quantity"):name+"#",key->new ArrayList<>()).add(item.getTextContent());}
            }
        }
        return all;
    }
    private static List<String> slots(String text){List<String> found=new ArrayList<>();Matcher slot=SLOT.matcher(text);while(slot.find())found.add(slot.group());Collections.sort(found);return found;}

    @Test public void everyTranslationFitsTheEnglish()throws Exception {
        Map<String,List<String>> english=read(new File(res(),"values"));List<String> wrong=new ArrayList<>();
        assertTrue(english.containsKey("core_messages#"));
        for(File folder:Objects.requireNonNull(res().listFiles((dir,name)->name.matches("values-(b\\+.+|[a-z]{2,3}(-r[A-Z]{2})?)"))))
            for(Map.Entry<String,List<String>> entry:read(folder).entrySet()){
                String name=entry.getKey(),at=folder.getName()+" "+name;List<String> shown=entry.getValue();
                // CoreText pairs this list with the English one by position. A translated copy goes stale with the next new message.
                if(name.equals("core_messages#")){wrong.add(at+": leave this list out");continue;}
                List<String> source=english.get(name);if(source==null&&name.contains("/"))source=english.get(name.substring(0,name.indexOf('/'))+"/other");
                if(source==null){wrong.add(at+": not in the English");continue;}
                if(source.size()!=shown.size()){wrong.add(at+": "+shown.size()+" entries, not "+source.size());continue;}
                for(int i=0;i<shown.size();i++)if(!slots(source.get(i)).equals(slots(shown.get(i))))wrong.add(at+": "+shown.get(i));
            }
        assertEquals(Collections.emptyList(),wrong);
    }
}
