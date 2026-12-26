package cn.paperfly.workbench;
import org.json.*;
/** Build genuine legacy fields, rather than just changing a new document's version number. */
public final class LegacyWorkspaceFixture {
 public static JSONObject downgrade(JSONObject root,int version)throws Exception{
  root.put("schemaVersion",version);
  if(version<32&&root.has("menuPreferences"))root.getJSONObject("menuPreferences").remove("menuSlots");
  if(version<31&&root.has("menuPreferences"))root.getJSONObject("menuPreferences").remove("parallelMenusPinned");
  if(version<30&&root.has("menuPreferences")){
   root.getJSONObject("menuPreferences").remove("parallelDockRight");
   root.getJSONObject("menuPreferences").remove("parallelDockHeightPermille");
  }
  if(version<31)root.remove("parallelLayouts");
  if(version<27){
   root.remove("desktopGestures");
   if(root.has("menuPreferences")){
    JSONObject menu=root.getJSONObject("menuPreferences");
    if(menu.has("screenOnMode"))menu.put("keepScreenOn","ALWAYS".equals(menu.remove("screenOnMode")));
   }
  }
  if(version<22)root.remove("imeWidthCompat");
  if(version<32&&root.has("menuPreferences"))root.getJSONObject("menuPreferences").remove("unlimitedCanvasBudget");
  if(version<21&&root.has("menuPreferences"))root.getJSONObject("menuPreferences").remove("powerOverlay");
  if(version<19&&root.has("menuPreferences"))root.getJSONObject("menuPreferences").remove("keepScreenOn");
  if(version<18)root.remove("reloadAppPolicy");
  if(version<15)root.remove("displayProfiles");
  if(version<14)root.remove("menuPreferences");
  if(version<12)root.remove("autoImportRecentApps");
  if(version<11)root.remove("portraitChoices");
  convert(root.getJSONObject("current"),version);JSONArray saved=root.getJSONArray("saved");for(int i=0;i<saved.length();i++)convert(saved.getJSONObject(i),version);return root;
 }
 private static void convert(JSONObject definition,int version)throws Exception{
  if(version<32){
   JSONObject style=definition.getJSONObject("style");
   style.remove("customPortraitRailDp");style.remove("customLandscapeRailDp");
   style.remove("customPortraitHorizontalRailDp");style.remove("customLandscapeHorizontalRailDp");
   if(style.optInt("cardMode",0)==3)style.put("cardMode",0);
  }
  if(version<31&&definition.has("options"))definition.getJSONObject("options").remove("parallelVisibleCards");
  if(version<27)definition.getJSONObject("style").remove("flatRail");
  if(version<24){JSONObject style=definition.getJSONObject("style");style.remove("bottomRail");style.remove("bottomRailInPhonePortrait");}
  if(version<23)definition.getJSONObject("style").remove("topRail");
  if(version<9){JSONObject style=definition.getJSONObject("style");style.put("compactCards",style.getInt("cardMode")==1);style.remove("cardMode");}
  if(version<7)definition.remove("options");
  else if(version<10){
   JSONObject options=definition.getJSONObject("options");
   JSONArray entries=options.getJSONArray("dockEntries"),pins=new JSONArray();
   for(int i=0;i<entries.length();i++){
    JSONObject entry=entries.getJSONObject(i);
    if(entry.getString("kind").equals("app"))pins.put(entry.getString("component"));
    else {JSONArray members=entry.getJSONArray("members");for(int j=0;j<members.length();j++)pins.put(members.getString(j));}
   }
   options.put("pinnedApps",pins);options.remove("dockEntries");
  }
  JSONArray cards=definition.getJSONArray("cards");for(int i=0;i<cards.length();i++){
   JSONObject card=cards.getJSONObject(i);JSONArray targets=card.getJSONArray("apps");
   if(version<13)for(int j=0;j<targets.length();j++)targets.getJSONObject(j).remove("userId");
   if(version<8){card.put("firstWeight",targets.length()==1?.5:card.getJSONObject("paneWeights").getDouble(targets.getJSONObject(0).getString("id")));card.remove("paneWeights");}
   if(version<6){JSONArray old=new JSONArray();for(int j=0;j<targets.length();j++)old.put(targets.getJSONObject(j).getString("component"));card.put("apps",old);card.put("focusedComponent",card.getString("focusedWindowId"));card.remove("focusedWindowId");}
  }
 }
}
