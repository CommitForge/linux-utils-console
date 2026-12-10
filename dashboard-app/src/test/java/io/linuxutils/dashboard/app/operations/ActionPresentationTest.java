package io.linuxutils.dashboard.app.operations;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
class ActionPresentationTest {
 @TempDir Path temp;
 @Test void metadataOnlyChangesPresentationAndSuggestions()throws Exception{
  Path json=temp.resolve("actions.json");Files.writeString(json,"""
   {"schemaVersion":1,"groups":[{"label":"AI","scriptKeys":["ai-manager"],"sections":[{"label":"Resources","operations":["ai.context"]}]}],"suggestions":{"input.context":["65536","524288"]}}
   """);
  var discovery=new ScriptDiscovery(new MockEnvironment(),Map.of("action-catalog",json.toString()));
  var view=new ActionPresentation(discovery);
  assertEquals(new ActionPresentation.Place("AI","Resources"),view.place("ai.context","ai-manager","Legacy"));
  assertEquals(List.of("65536","524288"),view.suggestions("input.context"));
  assertEquals(new ActionPresentation.Place("AI","Other"),view.place("ai.new","ai-manager","Legacy"));
  assertEquals(0,view.order("ai.context"));
 }
 @Test void invalidMetadataFallsBackWithoutAddingOperations()throws Exception{
  Path json=temp.resolve("actions.json");Files.writeString(json,"{broken}");
  var view=new ActionPresentation(new ScriptDiscovery(new MockEnvironment(),Map.of("action-catalog",json.toString())));
  assertEquals(new ActionPresentation.Place("Legacy","Other"),view.place("any","ai-manager","Legacy"));
  assertTrue(view.suggestions("input.context").isEmpty());
 }
}
