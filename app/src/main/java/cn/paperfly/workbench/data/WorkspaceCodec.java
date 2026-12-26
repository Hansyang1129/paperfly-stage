package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import cn.paperfly.workbench.model.MenuPreferences;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.DesktopGestures;
import cn.paperfly.workbench.model.ParallelLayoutPreferences;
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
import java.util.function.Supplier;

/** Versioned local format. New fields require a schema migration, not silent fallback. */
public final class WorkspaceCodec {
    private static final int UNIFIED_PREFERENCES = 27;
    private static final int GLOBAL_CORNER_SCOPE = 28;
    private static final int GLOBAL_PINCH_SCOPE = 29;
    private static final int PARALLEL_DOCK_POSITION = 30;
    private static final int PARALLEL_LAYOUTS = 31;
    private static final int CUSTOMIZATION_PREVIEW = 32;
    private static final int UNLIMITED_CANVAS_BUDGET = 34;
    public static final int SCHEMA_VERSION = UNLIMITED_CANVAS_BUDGET;

    public WorkspaceLibrary decode(String json) throws IOException {
        return decode(json, (Supplier<Map<Integer, String>>) Collections::emptyMap);
    }

    public WorkspaceLibrary decode(String json, Map<Integer, String> legacyParallelPresets) throws IOException {
        return decode(json, () -> legacyParallelPresets);
    }

    public WorkspaceLibrary decode(String json, Supplier<Map<Integer, String>> legacyParallelPresets) throws IOException {
        try {
            JSONObject root = new JSONObject(json);
            Object rawVersion = root.get("schemaVersion");
            if (!(rawVersion instanceof Integer)) throw new IllegalArgumentException("Invalid schema version");
            int version = (Integer) rawVersion;
            if (version < 1 || version > SCHEMA_VERSION) throw new IOException("工作台数据版本不受支持，请使用对应版本的 App");
            if (version == 25 || version == 26) {
                migrateDevelopmentFields(root, version);
                version = UNIFIED_PREFERENCES;
            }
            // Layouts, dual buttons and pinned menus forked from 27, independently
            // of the global-gesture releases. Only the layout preview wrote visible IDs.
            boolean layoutPreview = version == 28 && root.has("parallelLayouts");
            boolean layouts = version >= PARALLEL_LAYOUTS || layoutPreview;
            if (layouts != root.has("parallelLayouts"))
                throw new IllegalArgumentException("Unexpected parallel layout format");
            int definitionVersion = layoutPreview ? PARALLEL_LAYOUTS : version;
            int menuVersion = version;
            // Two independent previews wrote 32. The menu build used the 31 style format,
            // the rail build used the 31 menu format. Use one format for ALL definitions,
            // so mixed, partial and unrecognizable files cannot be silently rewritten.
            if (version == CUSTOMIZATION_PREVIEW) {
                if (root.getJSONObject("menuPreferences").has("menuSlots"))
                    definitionVersion = PARALLEL_LAYOUTS;
                else
                    menuVersion = PARALLEL_LAYOUTS;
            }
            List<WorkspaceDefinition> saved = new ArrayList<>();
            JSONArray items = root.getJSONArray("saved");
            for (int i = 0; i < items.length(); i++) saved.add(readDefinition(items.getJSONObject(i),definitionVersion));
            Map<String, WorkspaceLibrary.PortraitChoice> choices = version >= 11
                    ? readPortraitChoices(root.getJSONObject("portraitChoices")) : Collections.emptyMap();
            Object autoImport = version >= 12 ? root.get("autoImportRecentApps") : false;
            if (!(autoImport instanceof Boolean)) throw new IllegalArgumentException("Invalid automatic import setting");
            MenuPreferences menuPreferences = version >= 14
                    ? readMenuPreferences(root.getJSONObject("menuPreferences"), menuVersion) : MenuPreferences.DEFAULT;
            if (version < 17) menuPreferences = menuPreferences.withRailKeepActive(false);
            ReloadAppPolicy reloadAppPolicy = version >= 18
                    ? ReloadAppPolicy.valueOf(requiredString(root, "reloadAppPolicy")) : ReloadAppPolicy.DEFAULT;
            Map<String, ImeWidthCompatChoice> imeWidthCompat = version >= 22
                    ? readImeWidthCompat(root.getJSONObject("imeWidthCompat")) : Collections.emptyMap();
            ParallelLayoutPreferences parallelLayouts = layouts
                    ? readParallelLayouts(root.getJSONObject("parallelLayouts"))
                    : ParallelLayoutPreferences.fromLegacyPresets(legacyParallelPresets == null ? null : legacyParallelPresets.get());
            if (layoutPreview && hasDockPosition(root.getJSONObject("menuPreferences")))
                throw new IllegalArgumentException("Conflicting preview fields");
            if (version >= 15) {
                Map<String, AppDisplayProfile> profiles = readDisplayProfiles(root.getJSONObject("displayProfiles"));
                return new WorkspaceLibrary(readDefinition(root.getJSONObject("current"), definitionVersion), saved, choices,
                        (Boolean) autoImport, menuPreferences, profiles, reloadAppPolicy, imeWidthCompat,
                        readGestures(root, version), parallelLayouts);
            }
            return new WorkspaceLibrary(readDefinition(root.getJSONObject("current"),version), saved, choices,
                    (Boolean) autoImport, menuPreferences).withParallelLayouts(parallelLayouts);
        } catch (JSONException | IllegalArgumentException error) {
            throw new IOException("工作台配置无法读取，原文件已保留", error);
        }
    }

    private DesktopGestures readGestures(JSONObject root, int version) throws JSONException {
        if (version < UNIFIED_PREFERENCES) return DesktopGestures.OFF;
        DesktopGestures mode = DesktopGestures.valueOf(requiredString(root, "desktopGestures"));
        if ((version == 28 || version == 29)
                && (root.has("parallelLayouts") || hasDockPosition(root.getJSONObject("menuPreferences"))))
            version = UNIFIED_PREFERENCES;
        // A file predating a gesture's global option cannot confer consent for that scope.
        if ((version < GLOBAL_CORNER_SCOPE && mode.cornerScope == DesktopGestures.Scope.GLOBAL)
                || (version < GLOBAL_PINCH_SCOPE && mode.pinchScope == DesktopGestures.Scope.GLOBAL))
            throw new IllegalArgumentException("Invalid legacy gesture scope");
        return mode;
    }

    // Three independent development builds used 25. Only the gesture branch advanced to 26.
    // Normalize the parsed document only. The repository commits after validating the entire library.
    private void migrateDevelopmentFields(JSONObject root, int version) throws JSONException {
        JSONObject menu = root.getJSONObject("menuPreferences");
        JSONObject currentStyle = root.getJSONObject("current").getJSONObject("style");
        boolean hasMode = menu.has("screenOnMode");
        boolean hasFlatRail = currentStyle.has("flatRail");
        boolean hasGestures = root.has("desktopGestures");
        if (!hasMode && !hasFlatRail && !hasGestures) {
            throw new IllegalArgumentException("Unrecognized development schema");
        }
        if (!hasMode) {
            MenuPreferences.ScreenOnMode mode = legacyScreenMode(menu, version);
            menu.remove("keepScreenOn");
            menu.put("screenOnMode", mode.name());
        }
        if (!hasFlatRail) {
            currentStyle.put("flatRail", false);
            JSONArray saved = root.getJSONArray("saved");
            for (int i = 0; i < saved.length(); i++) {
                JSONObject style = saved.getJSONObject(i).getJSONObject("style");
                if (style.has("flatRail")) throw new IllegalArgumentException("Inconsistent rail format");
                style.put("flatRail", false);
            }
        }
        if (version == 25) {
            DesktopGestures gestures = DesktopGestures.OFF;
            if (hasGestures) {
                // Retired edge-hold does not grant permission for corner or pinch.
                switch (requiredString(root, "desktopGestures")) {
                    case "OFF": case "EDGE": break;
                    case "THREE": case "BOTH": gestures = DesktopGestures.THREE; break;
                    default: throw new IllegalArgumentException("Invalid legacy desktop gesture");
                }
            }
            root.put("desktopGestures", gestures.name());
        }
    }

    private MenuPreferences.ScreenOnMode legacyScreenMode(JSONObject menu, int version) throws JSONException {
        return version >= 19 && requiredBoolean(menu, "keepScreenOn")
                ? MenuPreferences.ScreenOnMode.ALWAYS : MenuPreferences.ScreenOnMode.PRIMARY;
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
                    .put("desktopGestures", library.desktopGestures.name())
                    .put("reloadAppPolicy", library.reloadAppPolicy.name())
                    .put("menuPreferences", writeMenuPreferences(library.menuPreferences))
                    .put("parallelLayouts", writeParallelLayouts(library.parallelLayouts)).toString();
        } catch (JSONException error) { throw new IOException("工作台配置无法保存", error); }
    }

    private ParallelLayoutPreferences readParallelLayouts(JSONObject value) throws JSONException {
        JSONObject presetsObj = value.getJSONObject("presets");
        Map<Integer, String> presets = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = presetsObj.keys(); keys.hasNext();) {
            String key = keys.next();
            int count;
            switch (key) {
                case "2": count = 2; break;
                case "3": count = 3; break;
                case "4": count = 4; break;
                default: throw new IllegalArgumentException("Invalid parallel tile count key");
            }
            presets.put(count, requiredString(presetsObj, key));
        }
        JSONObject fractionsObj = value.getJSONObject("fractions");
        Map<String, List<Float>> fractions = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = fractionsObj.keys(); keys.hasNext();) {
            String presetName = keys.next();
            JSONArray raw = fractionsObj.getJSONArray(presetName);
            if (raw.length() != ParallelLayoutPreferences.AXIS_COUNT) {
                throw new IllegalArgumentException("Invalid parallel fraction length");
            }
            List<Float> list = new ArrayList<>(ParallelLayoutPreferences.AXIS_COUNT);
            for (int i = 0; i < raw.length(); i++) {
                Object item = raw.get(i);
                if (!(item instanceof Number)) throw new IllegalArgumentException("Expected numeric fraction");
                list.add(((Number) item).floatValue());
            }
            fractions.put(presetName, list);
        }
        return new ParallelLayoutPreferences(presets, fractions);
    }

    private JSONObject writeParallelLayouts(ParallelLayoutPreferences layouts) throws JSONException {
        JSONObject presetsObj = new JSONObject();
        for (Map.Entry<Integer, String> entry : layouts.presets.entrySet()) {
            presetsObj.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        JSONObject fractionsObj = new JSONObject();
        for (Map.Entry<String, List<Float>> entry : layouts.fractions.entrySet()) {
            JSONArray array = new JSONArray();
            for (Float value : entry.getValue()) array.put((double) value);
            fractionsObj.put(entry.getKey(), array);
        }
        return new JSONObject().put("presets", presetsObj).put("fractions", fractionsObj);
    }

    private MenuPreferences readMenuPreferences(JSONObject value, int version) throws JSONException {
        if (version >= UNIFIED_PREFERENCES && value.has("keepScreenOn"))
            throw new IllegalArgumentException("Conflicting screen modes");
        boolean pinnedPreview = version == 29 && hasDockPosition(value);
        boolean hasPinnedMenus = version >= PARALLEL_LAYOUTS || pinnedPreview;
        if (hasPinnedMenus != value.has("parallelMenusPinned"))
            throw new IllegalArgumentException("Unexpected parallel menu format");
        boolean hasMenuSlots = version >= CUSTOMIZATION_PREVIEW;
        if (hasMenuSlots != value.has("menuSlots"))
            throw new IllegalArgumentException("Unexpected menu slots format");
        return new MenuPreferences(
                requiredBoolean(value, "railKeepActive"),
                requiredBoolean(value, "workspaceFullscreen"),
                requiredBoolean(value, "parallelMode"),
                requiredBoolean(value, "touchGesturesEnabled"),
                version >= UNIFIED_PREFERENCES ? MenuPreferences.ScreenOnMode.valueOf(requiredString(value, "screenOnMode"))
                        : legacyScreenMode(value, version),
                version >= 21 && requiredBoolean(value, "powerOverlay"),
                readDockPosition(value, version),
                hasPinnedMenus ? requiredBoolean(value, "parallelMenusPinned")
                        : MenuPreferences.DEFAULT.parallelMenusPinned,
                hasMenuSlots ? readMenuSlots(value.getJSONObject("menuSlots")) : MenuSlots.DEFAULT,
                version >= UNLIMITED_CANVAS_BUDGET && requiredBoolean(value, "unlimitedCanvasBudget"));
    }

    private MenuSlots readMenuSlots(JSONObject value) throws JSONException {
        return new MenuSlots(
                MenuSlotAction.valueOf(requiredString(value, "stageHeroLeft")),
                MenuSlotAction.valueOf(requiredString(value, "stageHeroRight")),
                MenuSlotAction.valueOf(requiredString(value, "parallelHeroLeft")),
                MenuSlotAction.valueOf(requiredString(value, "parallelHeroRight")),
                MenuSlotAction.valueOf(requiredString(value, "phoneSideAction")));
    }

    private JSONObject writeMenuSlots(MenuSlots slots) throws JSONException {
        return new JSONObject()
                .put("stageHeroLeft", slots.stageHeroLeft.name())
                .put("stageHeroRight", slots.stageHeroRight.name())
                .put("parallelHeroLeft", slots.parallelHeroLeft.name())
                .put("parallelHeroRight", slots.parallelHeroRight.name())
                .put("phoneSideAction", slots.phoneSideAction.name());
    }

    private boolean hasDockPosition(JSONObject menu) {
        return menu.has("parallelDockRight") || menu.has("parallelDockHeightPermille");
    }

    private MenuPreferences.DockPosition readDockPosition(JSONObject menu, int version) throws JSONException {
        if (version < PARALLEL_DOCK_POSITION) {
            if (!hasDockPosition(menu)) return MenuPreferences.DockPosition.DEFAULT;
            if (version != 28 && version != 29) throw new IllegalArgumentException("Unexpected legacy Dock position");
        }
        Object height = menu.get("parallelDockHeightPermille");
        if (!(height instanceof Integer)) throw new IllegalArgumentException("Expected integer Dock height");
        return new MenuPreferences.DockPosition(requiredBoolean(menu, "parallelDockRight"), (Integer) height);
    }

    private JSONObject writeMenuPreferences(MenuPreferences preferences) throws JSONException {
        return new JSONObject()
                .put("railKeepActive", preferences.railKeepActive)
                .put("workspaceFullscreen", preferences.workspaceFullscreen)
                .put("parallelMode", preferences.parallelMode)
                .put("touchGesturesEnabled", preferences.touchGesturesEnabled)
                .put("screenOnMode", preferences.screenOnMode.name())
                .put("powerOverlay", preferences.powerOverlay)
                .put("parallelMenusPinned", preferences.parallelMenusPinned)
                .put("menuSlots", writeMenuSlots(preferences.slots))
                .put("parallelDockRight", preferences.dockPosition.right())
                .put("parallelDockHeightPermille", preferences.dockPosition.heightPermille())
                .put("unlimitedCanvasBudget", preferences.unlimitedCanvasBudget);
    }

    private boolean requiredBoolean(JSONObject value, String key) throws JSONException {
        Object item = value.get(key);
        if (!(item instanceof Boolean)) throw new IllegalArgumentException("Expected boolean");
        return (Boolean) item;
    }

    private int requiredInt(JSONObject value, String key) throws JSONException {
        Object item = value.get(key);
        if (!(item instanceof Integer)) throw new IllegalArgumentException("Expected integer");
        return (Integer) item;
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
        return migrateLegacy(components, Collections.emptyMap());
    }

    public WorkspaceLibrary migrateLegacy(String components, Map<Integer, String> legacyParallelPresets) throws IOException {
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
                    cards, WorkspaceStyle.DEFAULT), Collections.emptyList())
                    .withParallelLayouts(ParallelLayoutPreferences.fromLegacyPresets(legacyParallelPresets));
        } catch (JSONException error) { throw new IOException("旧工作台列表无法读取，原数据已保留", error); }
    }

    private WorkspaceDefinition readDefinition(JSONObject value,int version) throws JSONException {
        JSONObject style = value.getJSONObject("style");
        int cardMode=version>=9?requiredInt(style,"cardMode"):version>=2&&style.getBoolean("compactCards")?WorkspaceStyle.CARDS_COMPACT:WorkspaceStyle.CARDS_DEFAULT;
        boolean topRailInPhonePortrait=version>=16?requiredBoolean(style,"topRailInPhonePortrait"):true;
        boolean railHidden=version>=20?requiredBoolean(style,"railHidden"):false;
        boolean topRail=version>=23?requiredBoolean(style,"topRail"):false;
        boolean bottomRail=version>=24?requiredBoolean(style,"bottomRail"):false;
        boolean bottomRailInPhonePortrait=version>=24?requiredBoolean(style,"bottomRailInPhonePortrait"):false;
        int portraitRailDp = style.getInt("portraitRailDp");
        int landscapeRailDp = style.getInt("landscapeRailDp");
        float maxRailFraction = (float) style.getDouble("maxRailFraction");
        int customPortraitRailDp = portraitRailDp;
        int customLandscapeRailDp = landscapeRailDp;
        int customPortraitHorizontalRailDp = WorkspaceStyle.DEFAULT_HORIZONTAL_RAIL_DP;
        int customLandscapeHorizontalRailDp = WorkspaceStyle.DEFAULT_HORIZONTAL_RAIL_DP;
        if (version >= CUSTOMIZATION_PREVIEW) {
            customPortraitRailDp = requiredInt(style, "customPortraitRailDp");
            customLandscapeRailDp = requiredInt(style, "customLandscapeRailDp");
            customPortraitHorizontalRailDp = requiredInt(style, "customPortraitHorizontalRailDp");
            customLandscapeHorizontalRailDp = requiredInt(style, "customLandscapeHorizontalRailDp");
        } else {
            if (cardMode == WorkspaceStyle.CARDS_CUSTOM)
                throw new IllegalArgumentException("Invalid legacy card mode");
            if (style.has("customPortraitRailDp") || style.has("customLandscapeRailDp")
                    || style.has("customPortraitHorizontalRailDp") || style.has("customLandscapeHorizontalRailDp"))
                throw new IllegalArgumentException("Unexpected custom rail dimensions");
            if (!Float.isFinite(maxRailFraction) || maxRailFraction < .1f || maxRailFraction > .4f)
                throw new IllegalArgumentException("Invalid rail dimensions");
            boolean legacyCustomSlider = maxRailFraction >= .35f - .001f
                    && (landscapeRailDp != WorkspaceStyle.DEFAULT_LANDSCAPE_RAIL_DP
                    || portraitRailDp != WorkspaceStyle.DEFAULT_PORTRAIT_RAIL_DP);
            if (legacyCustomSlider) {
                if (cardMode == WorkspaceStyle.CARDS_DEFAULT) cardMode = WorkspaceStyle.CARDS_CUSTOM;
                portraitRailDp = WorkspaceStyle.DEFAULT_PORTRAIT_RAIL_DP;
                landscapeRailDp = WorkspaceStyle.DEFAULT_LANDSCAPE_RAIL_DP;
                maxRailFraction = WorkspaceStyle.DEFAULT_MAX_RAIL_FRACTION;
            }
        }
        WorkspaceStyle preferences = new WorkspaceStyle(style.getInt("backgroundStart"), style.getInt("backgroundMiddle"),
                style.getInt("backgroundEnd"), portraitRailDp, landscapeRailDp,
                maxRailFraction,version>=2&&style.getBoolean("railRight"),cardMode,
                version>=2?(float)style.getDouble("primaryScale"):1f,version>=2?style.getString("backgroundUri"):"",
                version>=3?(float)style.getDouble("aspectRatio"):0,version>=4&&style.getBoolean("wallpaperBackground"),
                WorkspaceStyle.RailEdge.fromFlags(topRailInPhonePortrait,bottomRailInPhonePortrait),railHidden,
                WorkspaceStyle.RailEdge.fromFlags(topRail,bottomRail),
                version >= UNIFIED_PREFERENCES && requiredBoolean(style, "flatRail"),
                customPortraitRailDp, customLandscapeRailDp,
                customPortraitHorizontalRailDp, customLandscapeHorizontalRailDp);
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
        if (version < PARALLEL_LAYOUTS && options.has("parallelVisibleCards"))
            throw new IllegalArgumentException("Unexpected parallel card list");
        List<String> parallelVisible = version >= PARALLEL_LAYOUTS
                ? strings(options.getJSONArray("parallelVisibleCards"))
                : Collections.emptyList();
        return WorkspaceOptions.fromDockEntries(entries, recent, minimizedIds, visible, autoHide, parallelVisible);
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
                .put("parallelVisibleCards", new JSONArray(options.parallelVisibleCards))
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
                .put("flatRail",style.flatRail).put("railHidden",style.railHidden).put("topRail",style.topRail)
                .put("bottomRail",style.railEdge==WorkspaceStyle.RailEdge.BOTTOM)
                .put("bottomRailInPhonePortrait",style.phonePortraitEdge==WorkspaceStyle.RailEdge.BOTTOM)
                .put("customPortraitRailDp",style.customPortraitRailDp)
                .put("customLandscapeRailDp",style.customLandscapeRailDp)
                .put("customPortraitHorizontalRailDp",style.customPortraitHorizontalRailDp)
                .put("customLandscapeHorizontalRailDp",style.customLandscapeHorizontalRailDp);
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
