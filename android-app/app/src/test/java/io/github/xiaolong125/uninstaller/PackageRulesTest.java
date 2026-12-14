package io.github.xiaolong125.uninstaller;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
public class PackageRulesTest {
 @Test public void searchesChineseName(){assertTrue(PackageRules.matches("微信输入法","com.tencent.wetype","微信"));}
 @Test public void searchesEnglishIgnoringCase(){assertTrue(PackageRules.matches("Google Play Store","com.android.vending"," PLAY STORE "));}
 @Test public void searchesPackage(){assertTrue(PackageRules.matches("相册","com.google.android.apps.photos","APPS.PHOTOS"));}
 @Test public void emptyQueryShowsApps(){assertTrue(PackageRules.matches("应用","com.example.app","  "));}
 @Test public void rejectsShellInjection(){assertFalse(PackageRules.valid("com.example.app; rm -rf /"));assertFalse(PackageRules.valid("com.app\nother"));assertFalse(PackageRules.valid("android"));assertFalse(PackageRules.valid(null));}
 @Test public void checksExactPackage(){assertFalse(PackageRules.containsExact("package:com.example.app.extra\n","com.example.app"));assertTrue(PackageRules.containsExact("package:com.example.app\r\npackage:com.other.app","com.example.app"));}
 @Test public void parsesPmUsers(){
  List<PackageRules.UserProfile> users = PackageRules.parsePmUsers("Users:\n\tUserInfo{0:机主:c13} running\n\tUserInfo{10:手机分身:10} running\n\tUserInfo{999:XSpace:800010}\n");
  assertEquals(3, users.size());
  assertEquals(0, users.get(0).id);
  assertTrue(users.get(0).running);
  assertEquals(10, users.get(1).id);
  assertEquals("手机分身", users.get(1).name);
  assertEquals("用户 10（手机分身）", users.get(1).shortLabel());
  assertEquals(999, users.get(2).id);
  assertFalse(users.get(2).running);
 }
 @Test public void parsesSerializedUsers(){
  List<PackageRules.UserProfile> users = PackageRules.parseSerializedUsers("10\t手机分身\t1\n0\t机主\t1\n");
  assertEquals(2, users.size());
  assertEquals(0, users.get(0).id);
  assertEquals(10, users.get(1).id);
 }
}
