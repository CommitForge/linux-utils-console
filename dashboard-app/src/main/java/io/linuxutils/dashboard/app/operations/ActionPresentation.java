package io.linuxutils.dashboard.app.operations;
import java.nio.file.*;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** Optional display metadata owned by LinuxUtils. Never supplies commands or permissions. */
final class ActionPresentation {
 record Place(String group,String section){}
 private final Map<String,Place> actions=new HashMap<>(),scripts=new HashMap<>();
 private final Map<String,Integer> order=new HashMap<>();
 private final Map<String,List<String>> suggestions=new HashMap<>();
 ActionPresentation(ScriptDiscovery discovery){
  try{
   var found=discovery.find("action-catalog");if(found.selectedPath()==null)return;
   byte[] bytes;try(var in=Files.newInputStream(Path.of(found.selectedPath()),LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(65537);}if(bytes.length>65536)return;
   Map<?,?> raw=JsonMapper.builder().build().readValue(bytes,Map.class);
   if(!Integer.valueOf(1).equals(raw.get("schemaVersion")))return;
   if(!(raw.get("groups") instanceof List<?> groups)||groups.size()>9)throw new IllegalArgumentException();
   for(Object item:groups){var group=(Map<?,?>)item;String label=text(group.get("label"));
    if(group.get("scriptKeys") instanceof List<?> keys)for(Object key:keys)scripts.put(text(key),new Place(label,"Other"));
    var sections=(List<?>)group.get("sections");if(sections.size()>9)throw new IllegalArgumentException();
    for(Object entry:sections){var section=(Map<?,?>)entry;String name=text(section.get("label"));var ids=(List<?>)section.get("operations");if(ids.size()>9)throw new IllegalArgumentException();
     for(Object id:ids){String key=text(id);if(actions.put(key,new Place(label,name))!=null)throw new IllegalArgumentException();order.put(key,order.size());}
    }
   }
   if(raw.get("suggestions") instanceof Map<?,?> hints)for(var entry:hints.entrySet()){
    List<String> values=((List<?>)entry.getValue()).stream().limit(20).map(ActionPresentation::text).toList();suggestions.put(text(entry.getKey()),values);
   }
  }catch(Exception invalid){actions.clear();scripts.clear();suggestions.clear();order.clear();}
 }
 int order(String id){return order.getOrDefault(id,Integer.MAX_VALUE);}
 Place place(String id,String key,String fallback){return actions.getOrDefault(id,scripts.getOrDefault(key,new Place(fallback,"Other")));}
 List<String> suggestions(String name){return suggestions.getOrDefault(name,List.of());}
 private static String text(Object raw){if(!(raw instanceof String s)||s.isBlank()||s.length()>120||s.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException();return s;}
}
