package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import cn.paperfly.workbench.model.MenuPreferences;
import cn.paperfly.workbench.model.ReloadAppPolicy;
import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WindowPlacement;
import java.util.Map;
import java.util.LinkedHashMap;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceLibrary;
import cn.paperfly.workbench.model.WorkspaceStyle;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** Versioned local format. New fields require a schema migration, not silent fallback. */
public final class WorkspaceCodec {
    public static final int SCHEMA_VERSION = 25;

    public WorkspaceLibrary decode(String json) throws IOException {
        try {
            JSONObject root = new JSONObject(json);
            int version = root.getInt("schemaVersion");
            if (version < 1 || version > SCHEMA_VERSION) throw new IOException("工作台数据版本不受支持，请使用对应版本的 App");
            List<WorkspaceDefinition> saved = new ArrayList<>();
            JSONArray items = root.getJSONArray("saved");
            for (int i = 0; i < items.length(); i++) saved.add(readDefinition(items.getJSONObject(i),version));
            Map<String, WorkspaceLibrary.PortraitChoice> choices = version >= 11
                    ? readPortraitChoices(root.getJSONObject("portraitChoices")) : Collections.emptyMap();
            Object autoImport = version >= 12 ? root.get("autoImportRecentApps") : false;
            if (!(autoImport instanceof Boolean)) throw new IllegalArgumentException("Invalid automatic import setting");
            MenuPreferences menuPreferences = version >= 14
                    ? readMenuPreferences(root.getJSONObject("menuPreferences"), version) : MenuPreferences.DEFAULT;
            if (version < 17) menuPreferences = menuPreferences.withRailKeepActive(false);
            ReloadAppPolicy reloadAppPolicy = version >= 18
                    ? ReloadAppPolicy.valueOf(requiredString(root, "reloadAppPolicy")) : ReloadAppPolicy.DEFAULT;
            Map<String, ImeWidthCompatChoice> imeWidthCompat = version >= 22
                    ? readImeWidthCompat(root.getJSONObject("imeWidthCompat")) : Collections.emptyMap();
            if (version >= 15) {
                Map<String, AppDisplayProfile> profiles = readDisplayProfiles(root.getJSONObject("displayProfiles"));
                return new WorkspaceLibrary(readDefinition(root.getJSONObject("current"), version), saved, choices,
                        (Boolean) autoImport, menuPreferences, profiles, reloadAppPolicy, imeWidthCompat);
            }
            return new WorkspaceLibrary(readDefinition(root.getJSONObject("current"),version), saved, choices,
                    (Boolean) autoImport, menuPreferences);
        } catch (JSONException | IllegalArgumentException error) {
            throw new IOException("工作台配置无法读取，原文件已保留", error);
        }
    }

    public String encode(WorkspaceLibrary library) throws IOException {
        try {
            JSONArray saved = new JSONArray();
            for (WorkspaceDefinition definition : library.saved) saved.put(writeDefinition(definition));
            JSONObject choices = new JSONObject();
            for (Map.Entry<String, WorkspaceLibrary.PortraitChoice> entry : library.portraitChoices.entrySet())
                choices.put(entry.getKey(), entry.getValue().name());
            JSONObject profiles = new JSONObject();
            for (Map.Entry<String, AppDisplayProfile> entry : library.displayProfiles.entrySet()) {
                AppDisplayProfile profile = entry.getValue();
                profiles.put(entry.getKey(), new JSONObject()
                        .put("mode", profile.mode.name())
                        .put("scale", profile.scale.name()));
            }
            JSONObject imeCompat = new JSONObject();
            for (Map.Entry<String, ImeWidthCompatChoice> entry : library.imeWidthCompat.entrySet()) {
                imeCompat.put(entry.getKey(), entry.getValue().name());
            }
            return new JSONObject().put("schemaVersion", SCHEMA_VERSION)
                    .put("current", writeDefinition(library.current)).put("saved", saved)
                    .put("portraitChoices", choices)
                    .put("displayProfiles", profiles)
                    .put("imeWidthCompat", imeCompat)
                    .put("autoImportRecentApps", library.autoImportRecentApps)
                    .put("reloadAppPolicy", library.reloadAppPolicy.name())
                    .put("menuPreferences", writeMenuPreferences(library.menuPreferences)).toString();
        } catch (JSONException error) { throw new IOException("工作台配置无法保存", error); }
    }

    private MenuPreferences readMenuPreferences(JSONObject value, int version) throws JSONException {
        return new MenuPreferences(
                requiredBoolean(value, "railKeepActive"),
                requiredBoolean(value, "workspaceFullscreen"),
                requiredBoolean(value, "parallelMode"),
                requiredBoolean(value, "touchGesturesEnabled"),
                version >= 19 && requiredBoolean(value, "keepScreenOn"),
                version >= 21 && requiredBoolean(value, "powerOverlay"),
                version >= 25 && requiredBoolean(value, "unlimitedCanvasBudget"));
    }

    private JSONObject writeMenuPreferences(MenuPreferences preferences) throws JSONException {
        return new JSONObject()
                .put("railKeepActive", preferences.railKeepActive)
                .put("workspaceFullscreen", preferences.workspaceFullscreen)
                .put("parallelMode", preferences.parallelMode)
                .put("touchGesturesEnabled", preferences.touchGesturesEnabled)
                .put("keepScreenOn", preferences.keepScreenOn)
                .put("powerOverlay", preferences.powerOverlay)
                .put("unlimitedCanvasBudget", preferences.unlimitedCanvasBudget);
    }

    private boolean requiredBoolean(JSONObject value, String key) throws JSONException {
        Object item = value.get(key);
        if (!(item instanceof Boolean)) throw new IllegalArgumentException("Expected boolean");
        return (Boolean) item;
    }

    private Map<String, WorkspaceLibrary.PortraitChoice> readPortraitChoices(JSONObject value) throws JSONException {
        Map<String, WorkspaceLibrary.PortraitChoice> choices = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = value.keys(); keys.hasNext();) {
            String packageName = keys.next();
            choices.put(packageName, WorkspaceLibrary.PortraitChoice.valueOf(requiredString(value, packageName)));
        }
        return choices;
    }

    private Map<String, AppDisplayProfile> readDisplayProfiles(JSONObject value) throws JSONException {
        Map<String, AppDisplayProfile> profiles = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = value.keys(); keys.hasNext();) {
            String packageName = keys.next();
            JSONObject item = value.getJSONObject(packageName);
            AppDisplayProfile.Mode mode = AppDisplayProfile.Mode.valueOf(requiredString(item, "mode"));
            AppDisplayProfile.Scale scale = AppDisplayProfile.Scale.valueOf(requiredString(item, "scale"));
            profiles.put(packageName, new AppDisplayProfile(mode, scale));
        }
        return profiles;
    }

    private Map<String, ImeWidthCompatChoice> readImeWidthCompat(JSONObject value) throws JSONException {
        Map<String, ImeWidthCompatChoice> choices = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = value.keys(); keys.hasNext();) {
            String packageName = keys.next();
            choices.put(packageName, ImeWidthCompatChoice.valueOf(requiredString(value, packageName)));
        }
        return choices;
    }

    public WorkspaceLibrary migrateLegacy(String components) throws IOException {
        try {
            JSONArray values = new JSONArray(components);
            List<WorkspaceCard> cards = new ArrayList<>();
            HashSet<String> packages = new HashSet<>();
            for (int i = 0; i < values.length(); i++) {
                if (!(values.get(i) instanceof String)) continue;
                AppTarget app;
                try { app = new AppTarget(values.getString(i)); }
                catch (IllegalArgumentException invalid) { continue; }
                if (packages.add(app.packageName)) cards.add(WorkspaceCard.single(UUID.randomUUID().toString(), app));
            }
            return new WorkspaceLibrary(new WorkspaceDefinition(WorkspaceDefinition.CURRENT_ID, "当前工作台",
                    cards, WorkspaceStyle.DEFAULT), Collections.emptyList());
        } catch (JSONException error) { throw new IOException("旧工作台列表无法读取，原数据已保留", error); }
    }

    private WorkspaceDefinition readDefinition(JSONObject value,int version) throws JSONException {
        JSONObject style = value.getJSONObject("style");
        int cardMode=version>=9?style.getInt("cardMode"):version>=2&&style.getBoolean("compactCards")?WorkspaceStyle.CARDS_COMPACT:WorkspaceStyle.CARDS_DEFAULT;
        boolean topRailInPhonePortrait=version>=16?requiredBoolean(style,"topRailInPhonePortrait"):true;
        boolean railHidden=version>=20?requiredBoolean(style,"railHidden"):false;
        boolean topRail=version>=23?requiredBoolean(style,"topRail"):false;
        boolean bottomRail=version>=24?requiredBoolean(style,"bottomRail"):false;
        boolean bottomRailInPhonePortrait=version>=24?requiredBoolean(style,"bottomRailInPhonePortrait"):false;
        WorkspaceStyle preferences = new WorkspaceStyle(style.getInt("backgroundStart"), style.getInt("backgroundMiddle"),
                style.getInt("backgroundEnd"), style.getInt("portraitRailDp"), style.getInt("landscapeRailDp"),
                (float) style.getDouble("maxRailFraction"),version>=2&&style.getBoolean("railRight"),cardMode,
                version>=2?(float)style.getDouble("primaryScale"):1f,version>=2?style.getString("backgroundUri"):"",
                version>=3?(float)style.getDouble("aspectRatio"):0,version>=4&&style.getBoolean("wallpaperBackground"),
                WorkspaceStyle.RailEdge.fromFlags(topRailInPhonePortrait,bottomRailInPhonePortrait),railHidden,
                WorkspaceStyle.RailEdge.fromFlags(topRail,bottomRail));
        List<WorkspaceCard> cards = new ArrayList<>();
        JSONArray items = value.getJSONArray("cards");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            List<AppTarget> apps = new ArrayList<>();
            JSONArray targets = item.getJSONArray("apps");
            for (int j = 0; j < targets.length(); j++) {
                if(version>=6){JSONObject target=targets.getJSONObject(j);apps.add(new AppTarget(target.getString("id"),target.getString("component"),version>=13?target.optInt("userId",0):0));}
                else apps.add(new AppTarget(targets.getString(j)));
            }
            Map<String,WindowPlacement> placements=new LinkedHashMap<>();
            if(version>=5){
                JSONObject positions=item.getJSONObject("placements");
                for(java.util.Iterator<String> keys=positions.keys();keys.hasNext();){
                    String key=keys.next();
                    JSONObject p=positions.getJSONObject(key);
                    placements.put(key,new WindowPlacement((float)p.getDouble("x"),(float)p.getDouble("y"),(float)p.getDouble("width"),(float)p.getDouble("height"),version>=6?p.getInt("order"):0));
                }
                if(placements.size()!=apps.size())throw new IllegalArgumentException("Missing window placement");
            }
            Map<String,Float> weights;
            if(version>=8){weights=new LinkedHashMap<>();JSONObject panes=item.getJSONObject("paneWeights");
                for(java.util.Iterator<String> keys=panes.keys();keys.hasNext();){String key=keys.next();weights.put(key,(float)panes.getDouble(key));}}
            else weights=cn.paperfly.workbench.model.SplitWeights.legacy(apps,version>=2?(float)item.getDouble("firstWeight"):.5f);
            cards.add(new WorkspaceCard(item.getString("id"), apps, version>=6?item.getString("focusedWindowId"):new AppTarget(item.getString("focusedComponent")).id,
                    weights,version>=2?item.getInt("axis"):0,version>=5&&item.getBoolean("freeform"),placements));
        }
        WorkspaceOptions options=WorkspaceOptions.DEFAULT;
        if(version>=7) options=readOptions(value.getJSONObject("options"),version);
        return new WorkspaceDefinition(value.getString("id"),value.getString("name"),cards,preferences,options);
    }

    private List<String> strings(JSONArray values)throws JSONException {List<String> result=new ArrayList<>();for(int i=0;i<values.length();i++){if(!(values.get(i) instanceof String))throw new IllegalArgumentException("Expected string");result.add(values.getString(i));}return result;}

    private WorkspaceOptions readOptions(JSONObject options, int version) throws JSONException {
        List<String> recent = strings(options.getJSONArray("recentApps"));
        List<String> minimized = strings(options.getJSONArray("minimizedWindows"));
        LinkedHashSet<String> minimizedIds = new LinkedHashSet<>(minimized);
        if (minimizedIds.size() != minimized.size()) throw new IllegalArgumentException("Duplicate minimized window");
        boolean visible = options.getBoolean("dockVisible"), autoHide = options.getBoolean("dockAutoHide");
        if (version < 10) return new WorkspaceOptions(strings(options.getJSONArray("pinnedApps")), recent, minimizedIds, visible, autoHide);

        List<DockEntry> entries = new ArrayList<>();
        JSONArray items = options.getJSONArray("dockEntries");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            switch (requiredString(item, "kind")) {
                case "app":
                    entries.add(DockEntry.app(requiredString(item, "component")));
                    break;
                case "folder":
                    entries.add(DockEntry.folder(requiredString(item, "id"), requiredString(item, "name"),
                            strings(item.getJSONArray("members"))));
                    break;
                default:
                    throw new IllegalArgumentException("Invalid Dock entry kind");
            }
        }
        return WorkspaceOptions.fromDockEntries(entries, recent, minimizedIds, visible, autoHide);
    }

    private String requiredString(JSONObject value, String key) throws JSONException {
        Object item = value.get(key);
        if (!(item instanceof String)) throw new IllegalArgumentException("Expected string");
        return (String) item;
    }

    private JSONObject writeOptions(WorkspaceOptions options) throws JSONException {
        JSONArray entries = new JSONArray();
        for (DockEntry entry : options.dockEntries) {
            if (entry.isFolder()) {
                entries.put(new JSONObject().put("kind", "folder").put("id", entry.id).put("name", entry.name)
                        .put("members", new JSONArray(entry.members)));
            } else {
                entries.put(new JSONObject().put("kind", "app").put("component", entry.component));
            }
        }
        return new JSONObject().put("dockEntries", entries).put("recentApps", new JSONArray(options.recentApps))
                .put("minimizedWindows", new JSONArray(options.minimizedWindows))
                .put("dockVisible", options.dockVisible).put("dockAutoHide", options.dockAutoHide);
    }

    private JSONObject writeDefinition(WorkspaceDefinition definition) throws JSONException {
        WorkspaceStyle style = definition.style;
        JSONObject preferences = new JSONObject().put("backgroundStart", style.backgroundStart)
                .put("backgroundMiddle", style.backgroundMiddle).put("backgroundEnd", style.backgroundEnd)
                .put("portraitRailDp", style.portraitRailDp).put("landscapeRailDp", style.landscapeRailDp)
                .put("maxRailFraction", (double) style.maxRailFraction).put("railRight",style.railRight)
                .put("cardMode",style.cardMode).put("primaryScale",(double)style.primaryScale).put("backgroundUri",style.backgroundUri).put("aspectRatio",(double)style.aspectRatio)
                .put("wallpaperBackground",style.wallpaperBackground).put("topRailInPhonePortrait",style.topRailInPhonePortrait)
                .put("railHidden",style.railHidden).put("topRail",style.topRail)
                .put("bottomRail",style.railEdge==WorkspaceStyle.RailEdge.BOTTOM)
                .put("bottomRailInPhonePortrait",style.phonePortraitEdge==WorkspaceStyle.RailEdge.BOTTOM);
        JSONArray cards = new JSONArray();
        for (WorkspaceCard card : definition.cards) {
            JSONArray apps = new JSONArray();
            for (AppTarget app : card.apps) {
                JSONObject target = new JSONObject().put("id",app.id).put("component",app.component);
                if (app.userId != 0) target.put("userId",app.userId);
                apps.put(target);
            }
            JSONObject positions=new JSONObject();
            for(Map.Entry<String,WindowPlacement> entry:card.placements.entrySet()){
                WindowPlacement p=entry.getValue();positions.put(entry.getKey(),new JSONObject().put("x",(double)p.x).put("y",(double)p.y).put("width",(double)p.width).put("height",(double)p.height).put("order",p.order));
            }
            JSONObject weights=new JSONObject();for(Map.Entry<String,Float> entry:card.paneWeights.entrySet())weights.put(entry.getKey(),(double)entry.getValue());
            cards.put(new JSONObject().put("id", card.id).put("apps", apps).put("focusedWindowId", card.focusedWindowId).put("paneWeights",weights).put("axis",card.axis).put("freeform",card.freeform).put("placements",positions));
        }
        return new JSONObject().put("id", definition.id).put("name", definition.name).put("cards", cards)
                .put("style", preferences).put("options", writeOptions(definition.options));
    }
}
