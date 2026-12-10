package io.linuxutils.dashboard.app.metrics;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
class GpuNamesTest {
 @TempDir Path temp;
 @Test void matchesRevisionAndRejectsControlCharacters(){
  String db="1234, A1, Example GPU\n1234, A2, Example Pro GPU\n";
  assertEquals("Example Pro GPU",GpuNames.amdName(db,"0x1234","0xa2"));
  assertEquals("",GpuNames.amdName(db,"0x1234","0xff"));
  assertEquals("",GpuNames.clean("Example\u001b[0m"));
 }
 @Test void namesComeFromRuntimeDatabaseAndUnknownStaysUnnamed()throws Exception{
  Path device=temp.resolve("device");Files.createDirectories(device);
  Files.writeString(device.resolve("vendor"),"0x1002");Files.writeString(device.resolve("device"),"0x1234");Files.writeString(device.resolve("revision"),"0xa1");
  Path db=temp.resolve("amdgpu.ids");Files.writeString(db,"1234, A1, Example GPU\n");
  assertEquals("Example GPU",new GpuNames(db,false).name(device));
  Files.writeString(device.resolve("revision"),"0xff");assertEquals("",new GpuNames(db,false).name(device));
 }
}
