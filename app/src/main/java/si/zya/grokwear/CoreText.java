package si.zya.grokwear;

import android.content.Context;
import android.content.res.Configuration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shows the core's messages in the watch's language. GrokCore, BotAccount and the call classes are plain Java and word
 * their messages in English, which logs, problem reports and saved state keep. Screens pass them through here, which
 * finds the English in res/values/core_messages.xml and answers with the same entry's translation. Text it doesn't
 * know, such as Grok's own words or a string that's already translated, comes back as it is.
 */
final class CoreText {
    private static final Pattern SLOT=Pattern.compile("%(\\d)\\$s");
    private static volatile CoreText current;private static volatile String currentLocales="";
    private final Map<String,String> exact=new HashMap<>();
    private final List<Template> templates=new ArrayList<>();

    private static final class Template {
        final Pattern english;final int[] order;final String shown;
        Template(String english,String shown){
            StringBuilder regex=new StringBuilder();List<Integer> slots=new ArrayList<>();Matcher slot=SLOT.matcher(english);int from=0;
            while(slot.find()){regex.append(Pattern.quote(english.substring(from,slot.start()))).append("(.+?)");slots.add(Integer.parseInt(slot.group(1)));from=slot.end();}
            regex.append(Pattern.quote(english.substring(from)));
            this.english=Pattern.compile(regex.toString(),Pattern.DOTALL);this.shown=shown;order=new int[slots.size()];for(int i=0;i<order.length;i++)order[i]=slots.get(i);
        }
        /** The translation with the message's own values in place, or null if this isn't that message. */
        String fill(String message){
            Matcher found=english.matcher(message);if(!found.matches())return null;
            Matcher slot=SLOT.matcher(shown);StringBuffer out=new StringBuffer(); // StringBuilder needs Android 14 here.
            while(slot.find()){int wanted=Integer.parseInt(slot.group(1));String value="";
                for(int i=0;i<order.length;i++)if(order[i]==wanted)value=found.group(i+1);
                slot.appendReplacement(out,Matcher.quoteReplacement(value));}
            return slot.appendTail(out).toString();
        }
    }

    /** english and shown are the same list in the two languages, entry by entry. */
    CoreText(String[] english,String[] shown){
        for(int i=0;i<english.length;i++){
            if(SLOT.matcher(english[i]).find())templates.add(new Template(english[i],shown[i]));
            else exact.putIfAbsent(english[i],shown[i]);
        }
    }

    String show(String message){
        if(message==null||message.isEmpty())return message;
        String whole=exact.get(message);if(whole!=null)return whole;
        for(Template template:templates){String filled=template.fill(message);if(filled!=null)return filled;}
        return message;
    }

    // Lint worries that an app bundle leaves out languages; the default strings asked for here are always installed.
    @android.annotation.SuppressLint("AppBundleLocaleChanges")
    static String show(Context context,String message){
        String locales=context.getResources().getConfiguration().getLocales().toLanguageTags();CoreText text=current;
        if(text==null||!locales.equals(currentLocales)){
            // The default strings are the English the core writes; asking for English skips the watch's language.
            Configuration english=new Configuration(context.getResources().getConfiguration());english.setLocale(Locale.ENGLISH);
            text=new CoreText(context.createConfigurationContext(english).getResources().getStringArray(R.array.core_messages),
                context.getResources().getStringArray(R.array.core_messages));
            current=text;currentLocales=locales;
        }
        return text.show(message);
    }
}
