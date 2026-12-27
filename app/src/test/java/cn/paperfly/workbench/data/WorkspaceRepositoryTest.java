package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.*;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class WorkspaceRepositoryTest {
    private static final class Disk implements WorkspaceStorage {
        String document,legacy="[\"a/.Main\",\"b/.Main\"]";int writes;boolean fail;
        public String read(){return document;}
        java.util.Map<Integer, String> legacyParallel = Collections.emptyMap();
        public java.util.Map<Integer, String> legacyParallelPresets(){return legacyParallel;}
        public String legacyComponents(){return legacy;}
        public void write(String value)throws IOException{if(fail)throw new IOException("Disk full");document=value;writes++;}
    }
    private final WorkspaceCodec codec=new WorkspaceCodec();

    @Test public void migrationIsOneTimeAndKeepsOrderAndStableIdsAcrossProcessRestart() throws Exception {
        Disk disk=new Disk();WorkspaceLibrary initial=new WorkspaceRepository(disk).load();
        String firstId=initial.current.cards.get(0).id;
        assertEquals("a/a.Main",initial.current.cards.get(0).apps.get(0).component);
        assertEquals("b/b.Main",initial.current.cards.get(1).apps.get(0).component);
        disk.legacy="[]";WorkspaceLibrary reopened=new WorkspaceRepository(disk).load();
        assertEquals(firstId,reopened.current.cards.get(0).id);assertEquals(2,reopened.current.cards.size());assertEquals(1,disk.writes);
    }

    @Test public void legacyMigrationKeepsUnavailableNamesAndSkipsInvalidAndDuplicateEntries() throws Exception {
        WorkspaceLibrary result=codec.migrateLegacy("[\"gone/.Main\",\"a/.Main\",\"a/.Other\",null,42,\"broken\"]");
        assertEquals(2,result.current.cards.size());assertEquals("gone/gone.Main",result.current.cards.get(0).focusedWindowId);
        assertTrue(codec.migrateLegacy("[]").current.cards.isEmpty());
        assertThrows(IOException.class,()->codec.migrateLegacy("bad json"));
    }

    @Test public void schemaRoundTripPreservesGroupsFocusSavedIdsAndStyle() throws Exception {
        WorkspaceDefinition current=codec.migrateLegacy("[]").current;
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main");
        WorkspaceCard group=new WorkspaceCard("group",Arrays.asList(a,b),b.component);
        WorkspaceStyle style=new WorkspaceStyle(0xff123456,0xffabcdef,0xff778899,90,170,.23f);
        WorkspaceDefinition preset=new WorkspaceDefinition("preset-writing","阅读与笔记",Collections.singletonList(group),style);
        WorkspaceLibrary reopened=codec.decode(codec.encode(new WorkspaceLibrary(current,Collections.singletonList(preset))));
        WorkspaceDefinition saved=reopened.saved.get(0);
        assertEquals("preset-writing",saved.id);assertEquals("阅读与笔记",saved.name);
        assertEquals("group",saved.cards.get(0).id);assertEquals(2,saved.cards.get(0).apps.size());assertEquals(b.component,saved.cards.get(0).focusedWindowId);
        assertArrayEquals(style.backgroundColors(),saved.style.backgroundColors());assertEquals(170,saved.style.landscapeRailDp);
        assertEquals(.23f,saved.style.maxRailFraction,0);
    }

    @Test public void updatingCurrentDraftDoesNotOverwriteSavedRecipe() throws Exception {
        Disk disk=new Disk();WorkspaceLibrary initial=codec.migrateLegacy(disk.legacy);
        WorkspaceDefinition saved=new WorkspaceDefinition("preset","学习",initial.current.cards,initial.current.style);
        disk.document=codec.encode(new WorkspaceLibrary(initial.current,Collections.singletonList(saved)));
        WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDraft draft=new WorkspaceDraft(repo.load().current);
        draft.remove("a/.Main");repo.saveCurrent(draft.snapshot());
        WorkspaceLibrary reopened=new WorkspaceRepository(disk).load();
        assertEquals(1,reopened.current.cards.size());assertEquals(2,reopened.saved.get(0).cards.size());
        assertEquals("preset",reopened.saved.get(0).id);
    }

    @Test public void failedWriteKeepsCommittedDataAndCanBeRetried() throws Exception {
        Disk disk=new Disk();WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDefinition before=repo.load().current;
        String good=disk.document;WorkspaceDraft draft=new WorkspaceDraft(before);draft.add("c/.Main");disk.fail=true;
        assertThrows(IOException.class,()->repo.saveCurrent(draft.snapshot()));assertEquals(good,disk.document);assertSame(before,repo.load().current);
        disk.fail=false;repo.saveCurrent(draft.snapshot());assertEquals(3,new WorkspaceRepository(disk).load().current.cards.size());
    }

    @Test public void failedMigrationDoesNotPublishAnUnsavedCache() throws Exception {
        Disk disk=new Disk();disk.fail=true;WorkspaceRepository repo=new WorkspaceRepository(disk);
        assertThrows(IOException.class,repo::load);assertNull(disk.document);
        disk.fail=false;assertEquals(2,repo.load().current.cards.size());assertEquals(1,disk.writes);
    }

    @Test public void corruptOrFutureFilesAreNeverReplacedWithLegacyOrEmptyData() throws Exception {
        String valid=codec.encode(codec.migrateLegacy("[]"));
        JSONObject missingCurrent=new JSONObject(valid);missingCurrent.remove("current");
        JSONObject missingAutoImport=new JSONObject(valid);missingAutoImport.remove("autoImportRecentApps");
        for(String invalid:Arrays.asList("broken",new JSONObject(valid).put("schemaVersion",99).toString(),
                missingCurrent.toString(),missingAutoImport.toString(),
                new JSONObject(valid).put("autoImportRecentApps","true").toString())) {
            Disk disk=new Disk();disk.document=invalid;WorkspaceRepository repo=new WorkspaceRepository(disk);
            assertThrows(IOException.class,repo::load);
            assertThrows(IOException.class,()->repo.saveCurrent(codec.migrateLegacy("[]").current));
            assertThrows(IOException.class,()->repo.setAutoImportRecentApps(true));
            assertEquals(invalid,disk.document);assertEquals(0,disk.writes);
        }
    }

    @Test public void unchangedSnapshotsDoNotCauseDiskWrites() throws Exception {
        Disk disk=new Disk();WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDefinition current=repo.load().current;
        repo.saveCurrent(current);repo.saveCurrent(current.withCards(current.cards));assertEquals(1,disk.writes);
    }
    @Test public void savedCommandsKeepIdsAndDraftIsIndependent()throws Exception{
        Disk disk=new Disk();WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDefinition initial=repo.load().current;
        WorkspaceDefinition saved=repo.saveAs(initial,"写作");WorkspaceDraft d=new WorkspaceDraft(initial);d.remove("a/.Main");repo.saveCurrent(d.snapshot());
        repo.rename(saved.id,"阅读");assertEquals(saved.id,repo.load().saved.get(0).id);
        WorkspaceDefinition loaded=repo.activate(saved.id);assertEquals(2,loaded.cards.size());assertEquals("current",loaded.id);
        repo.overwrite(saved.id,d.snapshot());assertEquals(1,repo.load().saved.get(0).cards.size());assertEquals(2,repo.load().current.cards.size());
        repo.delete(saved.id);assertTrue(repo.load().saved.isEmpty());assertEquals(2,repo.load().current.cards.size());assertThrows(IOException.class,()->repo.activate(saved.id));
    }
    @Test public void schemaOneMigratesToStyleAndSplitDefaultsWithoutLosingIds()throws Exception{
        JSONObject root=new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(root,1);
        JSONObject current=root.getJSONObject("current"),style=current.getJSONObject("style"),card=current.getJSONArray("cards").getJSONObject(0);
        for(String key:new String[]{"railRight","compactCards","primaryScale","backgroundUri"})style.remove(key);
        card.remove("axis");card.remove("firstWeight");String id=card.getString("id");
        WorkspaceLibrary library=codec.decode(root.toString());assertEquals(id,library.current.cards.get(0).id);assertEquals(.5f,library.current.cards.get(0).firstWeight,0);assertFalse(library.current.style.railRight);assertEquals(1f,library.current.style.primaryScale,0);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION,new JSONObject(codec.encode(library)).getInt("schemaVersion"));
    }
    @Test public void schemaTwoPreservesImageRailAndScale()throws Exception{
        WorkspaceDefinition current=codec.migrateLegacy("[]").current;
        WorkspaceStyle style=new WorkspaceStyle(1,2,3,100,170,.25f,true,true,.8f,"content://images/1");
        WorkspaceLibrary decoded=codec.decode(codec.encode(new WorkspaceLibrary(new WorkspaceDefinition("current","custom",current.cards,style),Collections.emptyList())));
        assertEquals("content://images/1",decoded.current.style.backgroundUri);assertTrue(decoded.current.style.railRight);assertTrue(decoded.current.style.compactCards);assertEquals(.8f,decoded.current.style.primaryScale,0);
    }
    @Test public void existingSchemaMigrationCommitsBeforeCacheAndRetriesOnWriteFailure()throws Exception{
        Disk disk=new Disk();JSONObject old=new JSONObject(codec.encode(codec.migrateLegacy(disk.legacy)));cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(old,2);
        JSONObject style=old.getJSONObject("current").getJSONObject("style");style.remove("aspectRatio");disk.document=old.toString();String untouched=disk.document;
        WorkspaceRepository repo=new WorkspaceRepository(disk);disk.fail=true;assertThrows(IOException.class,repo::load);assertEquals(untouched,disk.document);
        disk.fail=false;String id=old.getJSONObject("current").getJSONArray("cards").getJSONObject(0).getString("id");assertEquals(id,repo.load().current.cards.get(0).id);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION,new JSONObject(disk.document).getInt("schemaVersion"));
    }
    @Test public void savedThreeAppSetOpensAllThreeWithoutChangingTheSavedList()throws Exception{
        Disk disk=new Disk();WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDefinition before=repo.load().current;
        WorkspaceDraft selection=new WorkspaceDraft(new WorkspaceDefinition("current","选择应用",Collections.emptyList(),before.style));
        for(String app:Arrays.asList("browser/.Main","notes/.Main","chat/.Main"))selection.add(app);
        WorkspaceDefinition saved=repo.saveAs(selection.snapshot(),"办公");
        assertSame(before,repo.load().current);assertEquals(3,saved.cards.size());assertTrue(saved.cards.stream().allMatch(card->card.apps.size()==1));
        WorkspaceDefinition first=repo.activate(saved.id);assertArrayEquals(new String[]{"browser/browser.Main","notes/notes.Main","chat/chat.Main"},new WorkspaceDraft(first).components());
        WorkspaceDraft changed=new WorkspaceDraft(first);changed.add("extra/.Main");repo.saveCurrent(changed.snapshot());
        WorkspaceDefinition reopened=new WorkspaceRepository(disk).activate(saved.id);
        assertEquals(3,reopened.cards.size());assertArrayEquals(new WorkspaceDraft(first).components(),new WorkspaceDraft(reopened).components());
        assertEquals(saved.id,new WorkspaceRepository(disk).load().saved.get(0).id);
    }
    @Test public void schemaThreeAddsExplicitWallpaperFlagWithoutChangingExistingStyles()throws Exception{
        Disk disk=new Disk();JSONObject old=new JSONObject(codec.encode(codec.migrateLegacy(disk.legacy)));
        cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(old,3);JSONObject style=old.getJSONObject("current").getJSONObject("style");style.remove("wallpaperBackground");
        style.put("backgroundUri","content://images/kept");disk.document=old.toString();String original=disk.document;
        WorkspaceRepository repo=new WorkspaceRepository(disk);disk.fail=true;assertThrows(IOException.class,repo::load);assertEquals(original,disk.document);
        disk.fail=false;WorkspaceLibrary migrated=repo.load();assertFalse(migrated.current.style.wallpaperBackground);
        assertEquals("content://images/kept",migrated.current.style.backgroundUri);
        assertEquals(old.getJSONObject("current").getJSONArray("cards").getJSONObject(0).getString("id"),migrated.current.cards.get(0).id);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION,new JSONObject(disk.document).getInt("schemaVersion"));
    }
    @Test public void wallpaperRoundTripsAndRecentEntryCannotChangeSavedRecipe()throws Exception{
        Disk disk=new Disk();WorkspaceRepository repo=new WorkspaceRepository(disk);WorkspaceDefinition initial=repo.load().current;
        assertTrue(initial.style.wallpaperBackground);WorkspaceDefinition saved=repo.saveAs(initial,"原来的组合");
        String before=codec.encode(new WorkspaceLibrary(initial,Collections.singletonList(saved)));
        repo.enterRecent(Arrays.asList("c/.Main","b/.Main"));
        WorkspaceLibrary reopened=new WorkspaceRepository(disk).load();assertEquals(3,reopened.current.cards.size());
        assertEquals("c/c.Main",reopened.current.cards.get(0).focusedWindowId);assertTrue(reopened.current.style.wallpaperBackground);
        assertEquals(before,codec.encode(new WorkspaceLibrary(initial,reopened.saved)));
        String committed=disk.document;disk.fail=true;assertThrows(IOException.class,()->repo.enterRecent(Collections.singletonList("d/.Main")));
        assertEquals(committed,disk.document);assertEquals(3,repo.load().current.cards.size());
        disk.fail=false;repo.enterRecent(Collections.singletonList("d/.Main"));assertEquals(4,new WorkspaceRepository(disk).load().current.cards.size());
    }
    @Test public void invalidWallpaperFieldDoesNotOverwriteTheFile()throws Exception{
        Disk disk=new Disk();JSONObject invalid=new JSONObject(codec.encode(codec.migrateLegacy(disk.legacy)));
        invalid.getJSONObject("current").getJSONObject("style").remove("wallpaperBackground");disk.document=invalid.toString();
        assertThrows(IOException.class,()->new WorkspaceRepository(disk).load());assertEquals(0,disk.writes);
        assertThrows(IllegalArgumentException.class,()->new WorkspaceStyle(1,2,3,100,190,.2f,false,false,1f,"content://photo",0,true));
    }

    @Test public void schemaEightCompactFlagMigratesAndThreeModesRoundTrip()throws Exception{
        WorkspaceDefinition initial=codec.migrateLegacy("[\"a/.Main\"]").current;
        JSONObject legacy=new JSONObject(codec.encode(new WorkspaceLibrary(initial,Collections.emptyList())));
        cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(legacy,8);
        legacy.getJSONObject("current").getJSONObject("style").put("compactCards",true);
        WorkspaceLibrary migrated=codec.decode(legacy.toString());
        assertEquals(WorkspaceStyle.CARDS_COMPACT,migrated.current.style.cardMode);

        WorkspaceStyle icons=withCardMode(initial.style,WorkspaceStyle.CARDS_ICONS);
        WorkspaceDefinition current=initial.withStyle(icons);
        WorkspaceDefinition saved=initial.named("saved","紧凑组合").withStyle(withCardMode(initial.style,WorkspaceStyle.CARDS_COMPACT));
        WorkspaceLibrary reopened=codec.decode(codec.encode(new WorkspaceLibrary(current,Collections.singletonList(saved))));
        assertEquals(WorkspaceStyle.CARDS_ICONS,reopened.current.style.cardMode);
        assertEquals(WorkspaceStyle.CARDS_COMPACT,reopened.saved.get(0).style.cardMode);
        assertFalse(reopened.current.style.compactCards);assertTrue(reopened.saved.get(0).style.compactCards);
    }

    @Test public void invalidCardModePreservesTheSourceFile()throws Exception{
        Disk disk=new Disk();disk.document=codec.encode(codec.migrateLegacy("[\"a/.Main\"]"));
        JSONObject invalid=new JSONObject(disk.document);invalid.getJSONObject("current").getJSONObject("style").put("cardMode",4);
        disk.document=invalid.toString();String original=disk.document;
        assertThrows(IOException.class,()->new WorkspaceRepository(disk).load());
        assertEquals(original,disk.document);assertEquals(0,disk.writes);
    }

    @Test public void schemaTenMigrationAddsUndecidedPortraitChoicesAndKeepsRecipes() throws Exception {
        Disk disk = new Disk();
        WorkspaceDefinition current = codec.migrateLegacy(disk.legacy).current;
        WorkspaceDefinition saved = current.named("preset", "原来的组合");
        JSONObject expected = new JSONObject(codec.encode(new WorkspaceLibrary(current, Collections.singletonList(saved))));
        JSONObject old = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(expected.toString()), 10);
        disk.document = old.toString();
        String source = disk.document;
        WorkspaceRepository repo = new WorkspaceRepository(disk);

        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(source, disk.document);

        disk.fail = false;
        assertTrue(repo.load().portraitChoices.isEmpty());
        JSONObject migrated = new JSONObject(disk.document);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, migrated.getInt("schemaVersion"));
        assertEquals(0, migrated.getJSONObject("portraitChoices").length());
        assertEquals(expected.getJSONObject("current").toString(), migrated.getJSONObject("current").toString());
        assertEquals(expected.getJSONArray("saved").toString(), migrated.getJSONArray("saved").toString());
        assertEquals(1, disk.writes);
    }

    @Test public void schemaElevenDisablesAutomaticImportAndPreservesCardsRecipesAndPortraitChoices() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary initial = codec.migrateLegacy(disk.legacy);
        WorkspaceDefinition saved = initial.current.named("preset", "原来的组合");
        WorkspaceLibrary oldLibrary = initial.withSaved(Collections.singletonList(saved))
                .withPortraitChoice("a", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        JSONObject expected = new JSONObject(codec.encode(oldLibrary));
        JSONObject old = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(expected.toString()), 11);
        disk.document = old.toString();

        WorkspaceLibrary migrated = new WorkspaceRepository(disk).load();

        assertFalse(migrated.autoImportRecentApps);
        assertEquals(oldLibrary.portraitChoices, migrated.portraitChoices);
        JSONObject rewritten = new JSONObject(disk.document);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, rewritten.getInt("schemaVersion"));
        assertFalse(rewritten.getBoolean("autoImportRecentApps"));
        assertEquals(expected.getJSONObject("current").toString(), rewritten.getJSONObject("current").toString());
        assertEquals(expected.getJSONArray("saved").toString(), rewritten.getJSONArray("saved").toString());
    }

    @Test public void cloneUserIdentityRoundTripsAcrossCurrentAndSavedWorkspaces() throws Exception {
        AppTarget primary = new AppTarget("com.tencent.mm/.ui.LauncherUI");
        AppTarget clone = new AppTarget("com.tencent.mm/.ui.LauncherUI", 128);
        WorkspaceDefinition current = new WorkspaceDefinition("current", "当前", Arrays.asList(
                WorkspaceCard.single("primary-card", primary), WorkspaceCard.single("clone-card", clone)),
                WorkspaceStyle.DEFAULT);
        WorkspaceDefinition saved = current.named("saved", "分身组合");

        WorkspaceLibrary reopened = codec.decode(codec.encode(new WorkspaceLibrary(current,
                Collections.singletonList(saved))));
        AppTarget restored = reopened.current.cards.get(1).apps.get(0);

        assertEquals(128, restored.userId);
        assertEquals(clone.id, restored.id);
        assertEquals(clone.launchKey(), restored.launchKey());
        assertEquals(0, reopened.current.cards.get(0).apps.get(0).userId);
        assertEquals(128, reopened.saved.get(0).cards.get(1).apps.get(0).userId);
        JSONObject encoded = new JSONObject(codec.encode(reopened));
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, encoded.getInt("schemaVersion"));
        assertEquals(128, encoded.getJSONObject("current").getJSONArray("cards").getJSONObject(1)
                .getJSONArray("apps").getJSONObject(0).getInt("userId"));
    }

    @Test public void automaticImportRequiresOptInAndAnEmptyDraft() throws Exception {
        Disk disk = new Disk();
        disk.legacy = "[]";
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition empty = repo.load().current;
        assertFalse(repo.load().shouldAutoImportRecentApps());
        assertSame(empty, repo.enterRecentIfEnabled(Collections.singletonList("a/.Main")));

        repo.setAutoImportRecentApps(true);
        WorkspaceDefinition saved = repo.saveAs(empty, "空白组合");
        repo.setPortraitChoice("a", WorkspaceLibrary.PortraitChoice.FOLLOW);
        WorkspaceRepository reopened = new WorkspaceRepository(disk);
        assertTrue(reopened.load().shouldAutoImportRecentApps());
        WorkspaceDefinition imported = reopened.enterRecentIfEnabled(Collections.singletonList("a/.Main"));
        assertEquals("a/a.Main", imported.cards.get(0).focusedWindowId);
        assertSame(imported, reopened.enterRecentIfEnabled(Collections.singletonList("b/.Main")));
        assertTrue(reopened.load().autoImportRecentApps);
        assertEquals(saved.id, reopened.load().saved.get(0).id);
        assertTrue(reopened.load().saved.get(0).cards.isEmpty());

        reopened.setAutoImportRecentApps(false);
        reopened.saveCurrent(empty);
        WorkspaceRepository disabled = new WorkspaceRepository(disk);
        assertFalse(disabled.load().autoImportRecentApps);
        assertEquals(1, disabled.enterRecent(Collections.singletonList("b/.Main")).cards.size());
    }

    @Test public void failedAutomaticImportSettingWriteKeepsTheCommittedValueAndCanBeRetried() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary before = repo.setAutoImportRecentApps(true);
        String source = disk.document;
        disk.fail = true;

        assertThrows(IOException.class, () -> repo.setAutoImportRecentApps(false));
        assertEquals(source, disk.document);
        assertSame(before, repo.load());

        disk.fail = false;
        repo.setAutoImportRecentApps(false);
        assertFalse(new WorkspaceRepository(disk).load().autoImportRecentApps);
    }

    @Test public void portraitChoicesAreGlobalAcrossDraftAndRecipeWrites() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition current = repo.load().current;
        WorkspaceDefinition saved = repo.saveAs(current, "组合");
        WorkspaceLibrary chosen = repo.setPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        repo.setPortraitChoice("org.example.video", WorkspaceLibrary.PortraitChoice.FOLLOW);
        assertSame(current, chosen.current);
        assertSame(saved, chosen.saved.get(0));

        WorkspaceDraft draft = new WorkspaceDraft(current);
        draft.remove("a/.Main");
        repo.saveCurrent(draft.snapshot());
        repo.rename(saved.id, "新名称");
        repo.overwrite(saved.id, draft.snapshot());
        repo.activate(saved.id);
        repo.delete(saved.id);

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(2, reopened.portraitChoices.size());
        assertEquals(WorkspaceLibrary.PortraitChoice.PORTRAIT, reopened.portraitChoices.get("org.example.reader"));
        assertEquals(WorkspaceLibrary.PortraitChoice.FOLLOW, reopened.portraitChoices.get("org.example.video"));
        assertNull(reopened.portraitChoices.get("org.example.other"));
        assertTrue(reopened.saved.isEmpty());
    }

    @Test public void failedPortraitChoiceWriteRetainsSavedChoiceAndCanBeRetried() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary before = repo.setPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        String source = disk.document;

        disk.fail = true;
        assertThrows(IOException.class,
                () -> repo.setPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.FOLLOW));
        assertEquals(source, disk.document);
        assertSame(before, repo.load());

        disk.fail = false;
        repo.setPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.FOLLOW);
        assertEquals(WorkspaceLibrary.PortraitChoice.FOLLOW,
                new WorkspaceRepository(disk).load().portraitChoices.get("org.example.reader"));
        repo.setPortraitChoice("org.example.reader", null);
        int writes = disk.writes;
        assertTrue(repo.setPortraitChoice("org.example.reader", null).portraitChoices.isEmpty());
        assertEquals(writes, disk.writes);
        assertTrue(new WorkspaceRepository(disk).load().portraitChoices.isEmpty());
    }

    @Test public void invalidPortraitChoicesKeepTheOriginalConfiguration() throws Exception {
        String valid = codec.encode(codec.migrateLegacy("[]"));
        JSONObject missing = new JSONObject(valid);
        missing.remove("portraitChoices");
        for (String malformed : Arrays.asList(
                missing.toString(),
                new JSONObject(valid).put("portraitChoices", "PORTRAIT").toString(),
                new JSONObject(valid).put("portraitChoices", new JSONObject().put("org.example.reader", 1)).toString(),
                new JSONObject(valid).put("portraitChoices", new JSONObject().put("org.example.reader", "UNKNOWN")).toString(),
                new JSONObject(valid).put("portraitChoices", new JSONObject().put("a/.Main", "FOLLOW")).toString())) {
            Disk disk = new Disk();
            disk.document = malformed;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            assertThrows(IOException.class,
                    () -> repo.setPortraitChoice("org.example.valid", WorkspaceLibrary.PortraitChoice.FOLLOW));
            assertEquals(malformed, disk.document);
            assertEquals(0, disk.writes);
        }
    }

    @Test public void schemaFourteenMigratesPortraitChoicesIntoDisplayProfilesWhilePreservingMenuPreferences() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary base = codec.migrateLegacy(disk.legacy);
        WorkspaceDefinition saved = base.current.named("saved-recipe", "办公组合");
        MenuPreferences customMenu = new MenuPreferences(false, true, false, false);
        WorkspaceLibrary v14Source = base.withSaved(Collections.singletonList(saved))
                .withMenuPreferences(customMenu)
                .withPortraitChoice("com.eg.android.AlipayGphone", WorkspaceLibrary.PortraitChoice.PORTRAIT)
                .withPortraitChoice("tv.danmaku.bili", WorkspaceLibrary.PortraitChoice.FOLLOW);
        JSONObject downgraded = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(v14Source)), 14);
        assertFalse(downgraded.has("displayProfiles"));
        assertTrue(downgraded.has("menuPreferences"));
        disk.document = downgraded.toString();
        String original = disk.document;

        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(original, disk.document);

        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(customMenu, migrated.menuPreferences);
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.STANDARD),
                migrated.displayProfile("com.eg.android.AlipayGphone"));
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.STANDARD),
                migrated.displayProfile("tv.danmaku.bili"));
        assertEquals(AppDisplayProfile.DEFAULT, migrated.displayProfile("org.example.unset"));
        assertEquals("saved-recipe", migrated.saved.get(0).id);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
    }

    @Test public void schemaSixteenMigratesRailKeepActiveToOffWhilePreservingOtherPreferencesAndAllowsReEnabling() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary initial = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]")
                .withAutoImportRecentApps(true)
                .withMenuPreferences(new MenuPreferences(true, true, true, false));
        JSONObject v16 = new JSONObject(codec.encode(initial));
        cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(v16, 16);
        assertEquals(16, v16.getInt("schemaVersion"));
        assertTrue(v16.getJSONObject("menuPreferences").getBoolean("railKeepActive"));
        disk.document = v16.toString();
        String untouched = disk.document;

        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(untouched, disk.document);

        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.menuPreferences.railKeepActive);
        assertTrue(migrated.menuPreferences.workspaceFullscreen);
        assertTrue(migrated.menuPreferences.parallelMode);
        assertFalse(migrated.menuPreferences.touchGesturesEnabled);
        assertTrue(migrated.autoImportRecentApps);
        assertEquals(initial.current.cards.get(0).id, migrated.current.cards.get(0).id);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        // After migrating to schema 17, explicitly re-enabling railKeepActive must persist.
        repo.setMenuPreferences(migrated.menuPreferences.withRailKeepActive(true));
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertTrue(reopened.menuPreferences.railKeepActive);
        assertTrue(reopened.menuPreferences.workspaceFullscreen);
        assertTrue(reopened.menuPreferences.parallelMode);
        assertFalse(reopened.menuPreferences.touchGesturesEnabled);
    }

    @Test public void schemaNineteenMigratesRailHiddenToFalseAndSchemaTwentyPersistsAndValidatesIt() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary initial = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = initial.current.named("saved-rail", "常规组合");
        WorkspaceLibrary library = initial.withSaved(Collections.singletonList(saved));
        JSONObject v19 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(library)), 19);
        v19.getJSONObject("current").getJSONObject("style").remove("railHidden");
        v19.getJSONArray("saved").getJSONObject(0).getJSONObject("style").remove("railHidden");
        assertEquals(19, v19.getInt("schemaVersion"));
        assertFalse(v19.getJSONObject("current").getJSONObject("style").has("railHidden"));
        assertFalse(v19.getJSONArray("saved").getJSONObject(0).getJSONObject("style").has("railHidden"));
        disk.document = v19.toString();
        String untouched = disk.document;

        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(untouched, disk.document);

        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.current.style.railHidden);
        assertFalse(migrated.saved.get(0).style.railHidden);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        WorkspaceDefinition hiddenCurrent = migrated.current.withStyle(migrated.current.style.withRailHidden(true));
        repo.saveCurrent(hiddenCurrent);
        WorkspaceLibrary reloaded = new WorkspaceRepository(disk).load();
        assertTrue(reloaded.current.style.railHidden);
        assertFalse(reloaded.saved.get(0).style.railHidden);

        JSONObject missingField = new JSONObject(disk.document);
        missingField.getJSONObject("current").getJSONObject("style").remove("railHidden");
        JSONObject wrongType = new JSONObject(disk.document);
        wrongType.getJSONObject("current").getJSONObject("style").put("railHidden", "yes");
        for (String malformed : Arrays.asList(missingField.toString(), wrongType.toString())) {
            Disk bad = new Disk();
            bad.document = malformed;
            assertThrows(IOException.class, new WorkspaceRepository(bad)::load);
            assertEquals(malformed, bad.document);
            assertEquals(0, bad.writes);
        }
    }

    @Test public void schemaThirteenMigratesMenuPreferencesToDefaultsWithoutLosingData() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary initial = codec.migrateLegacy(disk.legacy)
                .withAutoImportRecentApps(true)
                .withPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        JSONObject old = new JSONObject(codec.encode(initial));
        cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(old, 13);
        assertFalse(old.has("menuPreferences"));
        assertFalse(old.has("displayProfiles"));
        disk.document = old.toString();
        String untouched = disk.document;

        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(untouched, disk.document);

        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(MenuPreferences.DEFAULT, migrated.menuPreferences);
        assertFalse(migrated.menuPreferences.railKeepActive);
        assertFalse(migrated.menuPreferences.workspaceFullscreen);
        assertFalse(migrated.menuPreferences.parallelMode);
        assertTrue(migrated.menuPreferences.touchGesturesEnabled);
        assertTrue(migrated.autoImportRecentApps);
        assertEquals(WorkspaceLibrary.PortraitChoice.PORTRAIT, migrated.portraitChoices.get("org.example.reader"));
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.STANDARD),
                migrated.displayProfile("org.example.reader"));
        assertEquals(initial.current.cards.get(0).id, migrated.current.cards.get(0).id);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
    }

    @Test public void displayProfilesPersistModesAndScalesGloballyWithoutMutatingSavedRecipes() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition initial = repo.load().current;
        WorkspaceDefinition saved = repo.saveAs(initial, "固定组合");

        repo.setDisplayProfile("com.sankuai.meituan",
                new AppDisplayProfile(AppDisplayProfile.Mode.MODERATE, AppDisplayProfile.Scale.LARGE));
        repo.setDisplayProfile("cn.wps.moffice_eng",
                new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.COMPACT));
        repo.setDisplayProfile("com.taobao.taobao",
                new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.STANDARD));

        WorkspaceDraft draft = new WorkspaceDraft(initial);
        draft.remove("a/.Main");
        repo.saveCurrent(draft.snapshot());
        repo.rename(saved.id, "重命名组合");

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.MODERATE, AppDisplayProfile.Scale.LARGE),
                reopened.displayProfile("com.sankuai.meituan"));
        assertEquals(WorkspaceLibrary.PortraitChoice.PORTRAIT,
                reopened.portraitChoices.get("com.sankuai.meituan"));
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.COMPACT),
                reopened.displayProfile("cn.wps.moffice_eng"));
        assertNull(reopened.portraitChoices.get("cn.wps.moffice_eng"));
        assertEquals(new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.STANDARD),
                reopened.displayProfile("com.taobao.taobao"));
        assertEquals(WorkspaceLibrary.PortraitChoice.FOLLOW,
                reopened.portraitChoices.get("com.taobao.taobao"));
        assertEquals(2, reopened.saved.get(0).cards.size());

        String committed = disk.document;
        disk.fail = true;
        assertThrows(IOException.class,
                () -> repo.setDisplayProfile("cn.wps.moffice_eng", AppDisplayProfile.DEFAULT));
        assertEquals(committed, disk.document);

        disk.fail = false;
        repo.setDisplayProfile("cn.wps.moffice_eng", AppDisplayProfile.DEFAULT);
        int writesAfterClear = disk.writes;
        repo.setDisplayProfile("cn.wps.moffice_eng", null);
        assertEquals(writesAfterClear, disk.writes);
        assertEquals(AppDisplayProfile.DEFAULT,
                new WorkspaceRepository(disk).load().displayProfile("cn.wps.moffice_eng"));
    }

    @Test public void invalidDisplayProfilesKeepTheOriginalConfiguration() throws Exception {
        String valid = codec.encode(codec.migrateLegacy("[]"));
        JSONObject missing = new JSONObject(valid);
        missing.remove("displayProfiles");
        for (String malformed : Arrays.asList(
                missing.toString(),
                new JSONObject(valid).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1).toString(),
                new JSONObject(valid).put("displayProfiles", "AUTO").toString(),
                new JSONObject(valid).put("displayProfiles", new JSONObject().put("org.example.app", "FILL")).toString(),
                new JSONObject(valid).put("displayProfiles", new JSONObject().put("a/.Main",
                        new JSONObject().put("mode", "FILL").put("scale", "STANDARD"))).toString(),
                new JSONObject(valid).put("displayProfiles", new JSONObject().put("org.example.app",
                        new JSONObject().put("mode", "UNKNOWN").put("scale", "STANDARD"))).toString(),
                new JSONObject(valid).put("displayProfiles", new JSONObject().put("org.example.app",
                        new JSONObject().put("mode", "PORTRAIT").put("scale", "HUGE"))).toString(),
                new JSONObject(valid).put("displayProfiles", new JSONObject().put("org.example.app",
                        new JSONObject().put("mode", "PORTRAIT"))).toString())) {
            Disk disk = new Disk();
            disk.document = malformed;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            assertThrows(IOException.class, repo::load);
            assertThrows(IOException.class,
                    () -> repo.setDisplayProfile("org.example.valid",
                            new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.LARGE)));
            assertEquals(malformed, disk.document);
            assertEquals(0, disk.writes);
        }
    }

    @Test public void menuPreferencesAreGlobalAcrossDraftAndRecipeOperationsAndProcessRestart() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition current = repo.load().current;
        WorkspaceDefinition saved = repo.saveAs(current, "办公组合");

        MenuPreferences custom = new MenuPreferences(true, true, true, false);
        WorkspaceLibrary updated = repo.setMenuPreferences(custom);
        assertSame(current, updated.current);
        assertSame(saved, updated.saved.get(0));
        assertEquals(custom, updated.menuPreferences);

        int writes = disk.writes;
        assertSame(updated, repo.setMenuPreferences(new MenuPreferences(true, true, true, false)));
        assertEquals(writes, disk.writes);

        WorkspaceDraft draft = new WorkspaceDraft(current);
        draft.remove("a/.Main");
        repo.saveCurrent(draft.snapshot());
        repo.rename(saved.id, "学习组合");
        repo.overwrite(saved.id, draft.snapshot());
        repo.activate(saved.id);
        repo.setAutoImportRecentApps(true);
        repo.setPortraitChoice("org.example.reader", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        repo.delete(saved.id);

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(custom, reopened.menuPreferences);
        assertTrue(reopened.menuPreferences.railKeepActive);
        assertTrue(reopened.menuPreferences.workspaceFullscreen);
        assertTrue(reopened.menuPreferences.parallelMode);
        assertFalse(reopened.menuPreferences.touchGesturesEnabled);
    }

    @Test public void failedMenuPreferencesWriteKeepsCommittedValueAndCanBeRetried() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        MenuPreferences first = new MenuPreferences(false, true, false, true);
        WorkspaceLibrary before = repo.setMenuPreferences(first);
        String source = disk.document;

        MenuPreferences next = first.withParallelMode(true).withTouchGesturesEnabled(false);
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(next));
        assertEquals(source, disk.document);
        assertSame(before, repo.load());

        disk.fail = false;
        repo.setMenuPreferences(next);
        assertEquals(next, new WorkspaceRepository(disk).load().menuPreferences);
    }

    @Test public void invalidMenuPreferencesKeepTheOriginalConfiguration() throws Exception {
        String valid = codec.encode(codec.migrateLegacy("[]"));
        JSONObject missing = new JSONObject(valid);
        missing.remove("menuPreferences");
        JSONObject missingField = new JSONObject(valid);
        missingField.getJSONObject("menuPreferences").remove("railKeepActive");
        JSONObject wrongFieldType = new JSONObject(valid);
        wrongFieldType.getJSONObject("menuPreferences").put("workspaceFullscreen", "true");
        for (String malformed : Arrays.asList(
                missing.toString(),
                new JSONObject(valid).put("menuPreferences", true).toString(),
                missingField.toString(),
                wrongFieldType.toString())) {
            Disk disk = new Disk();
            disk.document = malformed;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            assertThrows(IOException.class, repo::load);
            assertThrows(IOException.class, () -> repo.setMenuPreferences(MenuPreferences.DEFAULT));
            assertEquals(malformed, disk.document);
            assertEquals(0, disk.writes);
        }
    }

    @Test public void schema15MigratesTopRailInPhonePortraitToEnabledAndPersistsChanges() throws Exception {
        String schema16 = codec.encode(codec.migrateLegacy("[]"));
        JSONObject schema15 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(schema16), 15);
        schema15.getJSONObject("current").getJSONObject("style").remove("topRailInPhonePortrait");
        Disk disk = new Disk();
        disk.document = schema15.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertTrue(migrated.current.style.topRailInPhonePortrait);

        WorkspaceStyle base = migrated.current.style;
        WorkspaceStyle disabled = new WorkspaceStyle(base.backgroundStart, base.backgroundMiddle, base.backgroundEnd,
                base.portraitRailDp, base.landscapeRailDp, base.maxRailFraction, base.railRight, base.cardMode,
                base.primaryScale, base.backgroundUri, base.aspectRatio, base.wallpaperBackground, false);
        repo.saveCurrent(new WorkspaceDefinition(migrated.current.id, migrated.current.name, migrated.current.cards, disabled, migrated.current.options));
        assertFalse(new WorkspaceRepository(disk).load().current.style.topRailInPhonePortrait);

        JSONObject corrupt = new JSONObject(disk.document);
        corrupt.getJSONObject("current").getJSONObject("style").put("topRailInPhonePortrait", "no");
        disk.document = corrupt.toString();
        assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());
    }

    @Test public void schema17MigratesReloadPolicyToKeepRunningPersistsAndIsolatesSavedRecipes() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        String encoded = codec.encode(seed);
        JSONObject schema17 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 17);
        assertFalse(schema17.has("reloadAppPolicy"));

        Disk disk = new Disk();
        disk.document = schema17.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertEquals(ReloadAppPolicy.KEEP_RUNNING, migrated.reloadAppPolicy);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        WorkspaceDefinition saved = repo.saveAs(migrated.current, "固定组合");
        WorkspaceDefinition filtered = repo.prepareReloadDraft(Collections.singleton("0/b"));
        assertEquals(1, filtered.cards.size());
        assertEquals("b/b.Main", filtered.cards.get(0).apps.get(0).component);
        // Saved recipe stays completely untouched.
        assertEquals(2, repo.load().saved.get(0).cards.size());
        assertEquals(saved.id, repo.load().saved.get(0).id);

        repo.setReloadAppPolicy(ReloadAppPolicy.START_EMPTY);
        assertEquals(ReloadAppPolicy.START_EMPTY, new WorkspaceRepository(disk).load().reloadAppPolicy);
        String beforeFailedPrepare = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.prepareReloadDraft(Collections.singleton("0/b")));
        assertEquals(beforeFailedPrepare, disk.document);
        assertEquals(1, repo.load().current.cards.size());

        disk.fail = false;
        WorkspaceDefinition emptied = repo.prepareReloadDraft(Collections.singleton("0/b"));
        assertTrue(emptied.cards.isEmpty());
        assertEquals(2, new WorkspaceRepository(disk).load().saved.get(0).cards.size());

        String committed = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setReloadAppPolicy(ReloadAppPolicy.RESTORE_LAST));
        assertEquals(committed, disk.document);

        disk.fail = false;
        repo.setReloadAppPolicy(ReloadAppPolicy.RESTORE_LAST);
        assertEquals(ReloadAppPolicy.RESTORE_LAST, new WorkspaceRepository(disk).load().reloadAppPolicy);
    }

    @Test public void invalidReloadAppPolicyKeepsOriginalConfiguration() throws Exception {
        String valid = codec.encode(codec.migrateLegacy("[]"));
        JSONObject missing = new JSONObject(valid);
        missing.remove("reloadAppPolicy");
        for (String malformed : Arrays.asList(
                missing.toString(),
                new JSONObject(valid).put("reloadAppPolicy", "SYNC_ALL").toString(),
                new JSONObject(valid).put("reloadAppPolicy", 1).toString())) {
            Disk disk = new Disk();
            disk.document = malformed;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            assertThrows(IOException.class, repo::load);
            assertThrows(IOException.class, () -> repo.setReloadAppPolicy(ReloadAppPolicy.START_EMPTY));
            assertEquals(malformed, disk.document);
            assertEquals(0, disk.writes);
        }
    }

    @Test public void schema18DefaultsToPrimaryAndPersistsChanges() throws Exception {
        String encoded = codec.encode(codec.migrateLegacy("[]"));
        JSONObject schema18 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 18);
        assertFalse(schema18.getJSONObject("menuPreferences").has("keepScreenOn"));
        Disk disk = new Disk();
        disk.document = schema18.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertEquals(ScreenOnMode.PRIMARY, migrated.menuPreferences.screenOnMode);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        repo.setMenuPreferences(migrated.menuPreferences.withScreenOnMode(ScreenOnMode.ALWAYS));
        WorkspaceLibrary persisted = new WorkspaceRepository(disk).load();
        assertEquals(ScreenOnMode.ALWAYS, persisted.menuPreferences.screenOnMode);
    }

    @Test public void oldManualPreferenceMigratesAndVisibleChoiceSurvivesOtherEdits() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary initial = codec.migrateLegacy(disk.legacy);
        WorkspaceDefinition saved = new WorkspaceDefinition("preset","学习",initial.current.cards,initial.current.style);
        String encoded = codec.encode(new WorkspaceLibrary(initial.current, Collections.singletonList(saved)));
        for (int version : new int[]{19, 24}) {
            for (boolean manual : new boolean[]{false,true}) {
                JSONObject old = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), version);
                old.getJSONObject("menuPreferences").put("keepScreenOn", manual);
                disk.document = old.toString();
                WorkspaceRepository repo = new WorkspaceRepository(disk);
                MenuPreferences prefs = repo.load().menuPreferences;
                assertEquals(manual ? ScreenOnMode.ALWAYS : ScreenOnMode.PRIMARY, prefs.screenOnMode);
                assertFalse(new JSONObject(disk.document).getJSONObject("menuPreferences").has("keepScreenOn"));
                MenuPreferences next = prefs.withScreenOnMode(ScreenOnMode.VISIBLE).withPowerOverlay(true)
                        .withTouchGesturesEnabled(false).withWorkspaceFullscreen(true).withParallelMode(true).withRailKeepActive(true);
                String before = disk.document;
                disk.fail = true;
                assertThrows(IOException.class, () -> repo.setMenuPreferences(next));
                assertEquals(before, disk.document);
                disk.fail = false;
                repo.setMenuPreferences(next);
                WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
                assertEquals(ScreenOnMode.VISIBLE, reopened.menuPreferences.screenOnMode);
                assertEquals("preset", reopened.saved.get(0).id);
                assertEquals(initial.current.cards.get(0).id, reopened.current.cards.get(0).id);
            }
        }
    }

    @Test public void malformedLegacyAndNewScreenPreferencesPreserveOriginalFile() throws Exception {
        String encoded = codec.encode(codec.migrateLegacy("[]"));
        for (int version : new int[]{24,WorkspaceCodec.SCHEMA_VERSION}) {
            for (Object invalid : new Object[]{null, 1, "INVALID"}) {
                JSONObject root = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), version);
                root.getJSONObject("menuPreferences").put(version==24 ? "keepScreenOn" : "screenOnMode", invalid);
                Disk disk = new Disk();
                disk.document = root.toString();
                assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());
                assertEquals(root.toString(), disk.document);
                assertEquals(0, disk.writes);
            }
        }
    }

    @Test public void schema20MigratesPowerOverlayToDisabledAndPersistsChanges() throws Exception {
        String encoded = codec.encode(codec.migrateLegacy("[]"));
        JSONObject schema20 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 20);
        assertFalse(schema20.getJSONObject("menuPreferences").has("powerOverlay"));
        Disk disk = new Disk();
        disk.document = schema20.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.menuPreferences.powerOverlay);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        repo.setMenuPreferences(migrated.menuPreferences.withPowerOverlay(true));
        WorkspaceLibrary persisted = new WorkspaceRepository(disk).load();
        assertTrue(persisted.menuPreferences.powerOverlay);

        JSONObject missingField = new JSONObject(disk.document);
        missingField.getJSONObject("menuPreferences").remove("powerOverlay");
        disk.document = missingField.toString();
        assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());

        JSONObject wrongType = new JSONObject(encoded);
        wrongType.getJSONObject("menuPreferences").put("powerOverlay", "yes");
        disk.document = wrongType.toString();
        assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());
    }

    @Test public void schema21MigratesWorkspaceModePersistsAllModesAndRejectsCorruptData() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        String encodedStage = codec.encode(seed);
        JSONObject schema21Stage = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encodedStage), 21);
        assertFalse(schema21Stage.getJSONObject("menuPreferences").has("workspaceMode"));
        Disk disk = new Disk();
        disk.document = schema21Stage.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migratedStage = repo.load();
        assertEquals(WorkspaceMode.STAGE, migratedStage.menuPreferences.workspaceMode);
        assertFalse(migratedStage.menuPreferences.parallelMode);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        String encodedParallel = codec.encode(seed.withMenuPreferences(MenuPreferences.DEFAULT.withParallelMode(true)));
        JSONObject schema21Parallel = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encodedParallel), 21);
        Disk parallelDisk = new Disk();
        parallelDisk.document = schema21Parallel.toString();
        WorkspaceLibrary migratedParallel = new WorkspaceRepository(parallelDisk).load();
        assertEquals(WorkspaceMode.PARALLEL, migratedParallel.menuPreferences.workspaceMode);
        assertTrue(migratedParallel.menuPreferences.parallelMode);

        for (WorkspaceMode mode : WorkspaceMode.values()) {
            MenuPreferences target = migratedStage.menuPreferences.withWorkspaceMode(mode);
            repo.setMenuPreferences(target);
            WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
            assertEquals(mode, reopened.menuPreferences.workspaceMode);
            assertEquals(mode == WorkspaceMode.PARALLEL, reopened.menuPreferences.parallelMode);
        }

        int writesBeforeNoOp = disk.writes;
        repo.setMenuPreferences(repo.load().menuPreferences);
        assertEquals(writesBeforeNoOp, disk.writes);

        String committed = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.STAGE)));
        assertEquals(committed, disk.document);
        disk.fail = false;
        repo.setMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.STAGE));
        assertEquals(WorkspaceMode.STAGE, new WorkspaceRepository(disk).load().menuPreferences.workspaceMode);

        String valid23 = disk.document;
        JSONObject missingMode = new JSONObject(valid23);
        missingMode.getJSONObject("menuPreferences").remove("workspaceMode");
        JSONObject unknownMode = new JSONObject(valid23);
        unknownMode.getJSONObject("menuPreferences").put("workspaceMode", "DESKTOP_X");
        JSONObject wrongType = new JSONObject(valid23);
        wrongType.getJSONObject("menuPreferences").put("workspaceMode", 2);
        JSONObject inconsistentFlag = new JSONObject(valid23);
        inconsistentFlag.getJSONObject("menuPreferences").put("workspaceMode", WorkspaceMode.OPEN_CANVAS.name());
        inconsistentFlag.getJSONObject("menuPreferences").put("parallelMode", true);
        for (String malformed : Arrays.asList(
                missingMode.toString(), unknownMode.toString(),
                wrongType.toString(), inconsistentFlag.toString())) {
            Disk badDisk = new Disk();
            badDisk.document = malformed;
            WorkspaceRepository badRepo = new WorkspaceRepository(badDisk);
            assertThrows(IOException.class, badRepo::load);
            assertEquals(malformed, badDisk.document);
            assertEquals(0, badDisk.writes);
        }
    }

    @Test public void desktopModePersistsWithoutRewritingGroupedDraftOrSavedRecipe() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition draft = repo.load().current;
        AppTarget a = draft.cards.get(0).apps.get(0);
        AppTarget b = draft.cards.get(1).apps.get(0);
        WorkspaceCard group = new WorkspaceCard("pair", Arrays.asList(a, b), b.id, .7f, 2);
        WorkspaceDefinition grouped = draft.withCards(Collections.singletonList(group));
        repo.saveCurrent(grouped);
        WorkspaceDefinition recipe = repo.saveAs(grouped, "阅读");
        MenuPreferences desktop = repo.load().menuPreferences.withWorkspaceMode(WorkspaceMode.PC_DESKTOP);
        String before = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(desktop));
        assertEquals(before, disk.document);
        assertEquals(WorkspaceMode.STAGE, repo.load().menuPreferences.workspaceMode);

        disk.fail = false;
        repo.setMenuPreferences(desktop);
        WorkspaceLibrary restored = new WorkspaceRepository(disk).load();
        assertEquals(WorkspaceMode.PC_DESKTOP, restored.menuPreferences.workspaceMode);
        assertFalse(restored.menuPreferences.parallelMode);
        assertEquals(recipe.id, restored.saved.get(0).id);
        for (WorkspaceDefinition definition : Arrays.asList(restored.current, restored.saved.get(0))) {
            assertEquals(1, definition.cards.size());
            WorkspaceCard pair = definition.cards.get(0);
            assertEquals(group.id, pair.id);
            assertEquals(group.focusedWindowId, pair.focusedWindowId);
            assertEquals(group.paneWeights, pair.paneWeights);
            assertEquals(group.axis, pair.axis);
        }
    }

    @Test public void schema21MigratesImeWidthCompatPersistsIsolatesRecipesAndProtectsCorruptValues() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition savedRecipe = seed.current.named("saved-ime", "办公");
        String encoded = codec.encode(seed.withSaved(Collections.singletonList(savedRecipe)));
        JSONObject schema21 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 21);
        assertFalse(schema21.has("imeWidthCompat"));

        Disk disk = new Disk();
        disk.document = schema21.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertTrue(migrated.imeWidthCompat.isEmpty());
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.AUTO,
                migrated.imeWidthCompat("com.baidu.input_hihonor"));
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        WorkspaceLibrary updated = repo.setImeWidthCompat(
                "com.samsung.android.honeyboard", cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH);
        assertEquals(savedRecipe.id, updated.saved.get(0).id);
        assertEquals(2, updated.saved.get(0).cards.size());
        repo.setImeWidthCompat("com.baidu.input_hihonor", cn.paperfly.workbench.model.ImeWidthCompatChoice.NATIVE_1_1);

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH,
                reopened.imeWidthCompat("com.samsung.android.honeyboard"));
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.NATIVE_1_1,
                reopened.imeWidthCompat("com.baidu.input_hihonor"));
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.AUTO,
                reopened.imeWidthCompat("com.tencent.wetype"));

        // Write failure retains previous committed state and allows retry.
        String committed = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setImeWidthCompat(
                "com.samsung.android.honeyboard", cn.paperfly.workbench.model.ImeWidthCompatChoice.AUTO));
        assertEquals(committed, disk.document);
        disk.fail = false;

        // Setting back to AUTO removes the entry from storage cleanly.
        repo.setImeWidthCompat("com.samsung.android.honeyboard", cn.paperfly.workbench.model.ImeWidthCompatChoice.AUTO);
        WorkspaceLibrary reset = new WorkspaceRepository(disk).load();
        assertFalse(reset.imeWidthCompat.containsKey("com.samsung.android.honeyboard"));
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.NATIVE_1_1,
                reset.imeWidthCompat("com.baidu.input_hihonor"));

        // Invalid or missing imeWidthCompat in schema 23 must fail without overwriting original data.
        String validDoc = disk.document;
        JSONObject missing = new JSONObject(validDoc);
        missing.remove("imeWidthCompat");
        for (String malformed : Arrays.asList(
                missing.toString(),
                new JSONObject(validDoc).put("imeWidthCompat", "ALIGN_WIDTH").toString(),
                new JSONObject(validDoc).put("imeWidthCompat", new JSONObject().put("com.example.ime", "BOGUS")).toString(),
                new JSONObject(validDoc).put("imeWidthCompat", new JSONObject().put("com.example.ime", 1)).toString(),
                new JSONObject(validDoc).put("imeWidthCompat", new JSONObject().put("bad/.pkg", "ALIGN_WIDTH")).toString())) {
            Disk corruptDisk = new Disk();
            corruptDisk.document = malformed;
            WorkspaceRepository corruptRepo = new WorkspaceRepository(corruptDisk);
            assertThrows(IOException.class, corruptRepo::load);
            assertEquals(malformed, corruptDisk.document);
            assertEquals(0, corruptDisk.writes);
        }
    }

    @Test public void schema22And23FromBothV1AndV2MigrateCleanlyToSchema28() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]")
                .withMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.PARALLEL))
                .withImeWidthCompat("com.samsung.android.honeyboard", cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH);
        String encoded = codec.encode(seed);

        // v1 1.4.0 schema 22: has imeWidthCompat, lacks workspaceMode and topRail
        JSONObject v1Schema22 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 22);
        assertTrue(v1Schema22.has("imeWidthCompat"));
        assertFalse(v1Schema22.getJSONObject("menuPreferences").has("workspaceMode"));
        Disk v1Disk = new Disk();
        v1Disk.document = v1Schema22.toString();
        WorkspaceLibrary migratedV1 = new WorkspaceRepository(v1Disk).load();
        assertEquals(WorkspaceMode.PARALLEL, migratedV1.menuPreferences.workspaceMode);
        assertEquals(cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH,
                migratedV1.imeWidthCompat("com.samsung.android.honeyboard"));
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(v1Disk.document).getInt("schemaVersion"));

        // Early 2.0 schema 22: has workspaceMode, lacks imeWidthCompat
        WorkspaceLibrary v2Seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]")
                .withMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.OPEN_CANVAS));
        JSONObject v2Schema22 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(v2Seed)), 22);
        v2Schema22.getJSONObject("menuPreferences").put("workspaceMode", WorkspaceMode.OPEN_CANVAS.name());
        v2Schema22.remove("imeWidthCompat");
        Disk v2Disk = new Disk();
        v2Disk.document = v2Schema22.toString();
        WorkspaceLibrary migratedV2 = new WorkspaceRepository(v2Disk).load();
        assertEquals(WorkspaceMode.OPEN_CANVAS, migratedV2.menuPreferences.workspaceMode);
        assertTrue(migratedV2.imeWidthCompat.isEmpty());
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(v2Disk.document).getInt("schemaVersion"));

        // Early 2.0 schema 23: has workspaceMode & imeWidthCompat, lacks topRail
        JSONObject v2Schema23 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(v2Seed)), 23);
        v2Schema23.getJSONObject("menuPreferences").put("workspaceMode", WorkspaceMode.OPEN_CANVAS.name());
        v2Schema23.getJSONObject("current").getJSONObject("style").remove("topRail");
        Disk v23Disk = new Disk();
        v23Disk.document = v2Schema23.toString();
        WorkspaceLibrary migratedV23 = new WorkspaceRepository(v23Disk).load();
        assertEquals(WorkspaceMode.OPEN_CANVAS, migratedV23.menuPreferences.workspaceMode);
        assertFalse(migratedV23.current.style.topRail);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(v23Disk.document).getInt("schemaVersion"));

        // v1 1.4.9 schema 27: has all unified v1 preferences, lacks workspaceMode
        JSONObject v1Schema27 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 27);
        assertFalse(v1Schema27.getJSONObject("menuPreferences").has("workspaceMode"));
        Disk v27Disk = new Disk();
        v27Disk.document = v1Schema27.toString();
        WorkspaceLibrary migratedV27 = new WorkspaceRepository(v27Disk).load();
        assertEquals(WorkspaceMode.PARALLEL, migratedV27.menuPreferences.workspaceMode);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(v27Disk.document).getInt("schemaVersion"));
    }

    @Test public void schema22MigratesTopRailPersistsAndProtectsCorruptValues() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition savedRecipe = seed.current.named("saved-rail", "办公");
        String encoded = codec.encode(seed.withSaved(Collections.singletonList(savedRecipe)));
        JSONObject schema22 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 22);
        assertFalse(schema22.getJSONArray("saved").getJSONObject(0).getJSONObject("style").has("topRail"));
        assertFalse(schema22.getJSONObject("current").getJSONObject("style").has("topRail"));

        Disk disk = new Disk();
        disk.document = schema22.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.current.style.topRail);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        WorkspaceStyle withTop = migrated.current.style.withRailPosition(false, true, false, true);
        repo.saveCurrent(migrated.current.withStyle(withTop));
        WorkspaceLibrary reloaded = new WorkspaceRepository(disk).load();
        assertTrue(reloaded.current.style.topRail);
        assertEquals(savedRecipe.id, reloaded.saved.get(0).id);
        assertFalse(reloaded.saved.get(0).style.topRail);

        String validDoc = disk.document;
        JSONObject missing = new JSONObject(validDoc);
        missing.getJSONObject("current").getJSONObject("style").remove("topRail");
        JSONObject wrongType = new JSONObject(validDoc);
        wrongType.getJSONObject("current").getJSONObject("style").put("topRail", "yes");
        for (String malformed : Arrays.asList(missing.toString(), wrongType.toString())) {
            Disk corruptDisk = new Disk();
            corruptDisk.document = malformed;
            assertThrows(IOException.class, () -> new WorkspaceRepository(corruptDisk).load());
            assertEquals(malformed, corruptDisk.document);
            assertEquals(0, corruptDisk.writes);
        }
    }

    private WorkspaceStyle withCardMode(WorkspaceStyle value,int mode){
        return new WorkspaceStyle(value.backgroundStart,value.backgroundMiddle,value.backgroundEnd,value.portraitRailDp,value.landscapeRailDp,
                value.maxRailFraction,value.railRight,mode,value.primaryScale,value.backgroundUri,value.aspectRatio,value.wallpaperBackground);
    }

    @Test public void schema23MigratesBottomRailAndProtectsIndependentSavedLayouts() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("keep-top", "工作").withStyle(
                seed.current.style.withRailPosition(false, false, true, true));
        JSONObject legacy = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 23);
        assertFalse(legacy.getJSONObject("current").getJSONObject("style").has("bottomRail"));
        Disk disk = new Disk();
        disk.document = legacy.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(legacy.toString(), disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceStyle.RailEdge.TOP, migrated.current.style.phonePortraitEdge);
        assertEquals(WorkspaceStyle.RailEdge.SIDE, migrated.current.style.railEdge);
        assertEquals(WorkspaceStyle.RailEdge.TOP, migrated.saved.get(0).style.railEdge);
        assertEquals(WorkspaceStyle.RailEdge.SIDE, migrated.saved.get(0).style.phonePortraitEdge);
        repo.saveCurrent(migrated.current.withStyle(migrated.current.style.withRailPosition(
                false, WorkspaceStyle.RailEdge.BOTTOM, false, WorkspaceStyle.RailEdge.BOTTOM)));
        WorkspaceLibrary loaded = new WorkspaceRepository(disk).load();
        assertEquals(WorkspaceStyle.RailEdge.BOTTOM, loaded.current.style.railEdge);
        assertEquals(WorkspaceStyle.RailEdge.BOTTOM, loaded.current.style.phonePortraitEdge);
        assertEquals(saved.id, loaded.saved.get(0).id);
        assertEquals(WorkspaceStyle.RailEdge.TOP, loaded.saved.get(0).style.railEdge);
        assertEquals(seed.current.cards.get(0).id, loaded.current.cards.get(0).id);
        for (String field : Arrays.asList("bottomRail", "bottomRailInPhonePortrait", "topRail")) {
            JSONObject bad = new JSONObject(disk.document);
            JSONObject style = bad.getJSONObject("current").getJSONObject("style");
            if (field.equals("topRail")) style.put(field, true);
            else if (field.equals("bottomRail")) style.remove(field);
            else style.put(field, "yes");
            Disk broken = new Disk();
            broken.document = bad.toString();
            assertThrows(IOException.class, () -> new WorkspaceRepository(broken).load());
            assertEquals(bad.toString(), broken.document);
            assertEquals(0, broken.writes);
        }
    }

    @Test public void schema24NeverOptsInAndGesturePreferencesSurviveEditsAndRetry() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("keep", "测试");
        Disk disk = new Disk();
        disk.document = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 24).toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertEquals(DesktopGestures.OFF, repo.load().desktopGestures);
        String original = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setDesktopGestures(DesktopGestures.ALL));
        assertEquals(original, disk.document);
        assertEquals(DesktopGestures.OFF, repo.load().desktopGestures);
        disk.fail = false;
        repo.setDesktopGestures(DesktopGestures.ALL);
        repo.setReloadAppPolicy(ReloadAppPolicy.START_EMPTY);
        repo.saveCurrent(seed.current);
        WorkspaceLibrary after = new WorkspaceRepository(disk).load();
        assertEquals(DesktopGestures.ALL, after.desktopGestures);
        assertEquals(saved.id, after.saved.get(0).id);
        assertEquals(seed.current.cards.get(0).id, after.current.cards.get(0).id);
        for (Object invalid : Arrays.asList(null, "BOTH", "EDGE", 1, true)) {
            Disk bad = new Disk();
            bad.document = new JSONObject(disk.document).put("desktopGestures",invalid).toString();
            assertThrows(IOException.class, () -> new WorkspaceRepository(bad).load());
            assertEquals(0, bad.writes);
        }
    }

    @Test public void desktopGestureSchema25DropsOnlyRetiredEdgeAndNeverOptsIn() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("keep", "组合");
        String json = codec.encode(seed.withSaved(Collections.singletonList(saved)));
        for (String mode : Arrays.asList("OFF", "EDGE", "THREE", "BOTH", "ALL", "PINCH", "CORNER")) {
            Disk disk = new Disk();
            disk.document = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(json), 25).put("desktopGestures", mode).toString();
            String original = disk.document;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            if (Arrays.asList("ALL", "PINCH", "CORNER").contains(mode)) {
                assertThrows(IOException.class, repo::load);
                assertEquals(0, disk.writes);
                assertEquals(original, disk.document);
                continue;
            }
            disk.fail = true;
            assertThrows(IOException.class, repo::load);
            assertEquals(original, disk.document);
            disk.fail = false;
            WorkspaceLibrary migrated = repo.load();
            assertEquals(mode.equals("THREE") || mode.equals("BOTH") ? DesktopGestures.THREE : DesktopGestures.OFF,
                    migrated.desktopGestures);
            assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
            assertEquals(saved.id, migrated.saved.get(0).id);
            assertEquals(seed.current.cards.get(0).id, migrated.current.cards.get(0).id);
        }
        for (DesktopGestures mode : DesktopGestures.values()) {
            assertEquals(mode, DesktopGestures.of(mode.three, mode.cornerScope, mode.pinchScope));
            assertEquals(mode, codec.decode(codec.encode(seed.withDesktopGestures(mode))).desktopGestures);
        }
    }

    private JSONObject developmentFixture(int version) throws Exception {
        AppTarget a = new AppTarget("missing/.Main"), b = new AppTarget("b/.Main");
        WorkspaceCard group = new WorkspaceCard("split", Arrays.asList(a, b), b.id);
        WorkspaceDefinition current = new WorkspaceDefinition(WorkspaceDefinition.CURRENT_ID, "草稿",
                Collections.singletonList(group), WorkspaceStyle.DEFAULT);
        WorkspaceLibrary seed = new WorkspaceLibrary(current, Collections.singletonList(current.named("preset", "组合")));
        return cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(seed)), version);
    }

    private void verifyMigration(JSONObject source, ScreenOnMode mode, DesktopGestures gestures,
                                 boolean flatCurrent, boolean flatSaved) throws Exception {
        Disk disk = new Disk();
        String before = disk.document = source.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(before, disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, disk.writes);
        assertEquals(mode, migrated.menuPreferences.screenOnMode);
        assertEquals(gestures, migrated.desktopGestures);
        assertEquals(flatCurrent, migrated.current.style.flatRail);
        assertEquals(flatSaved, migrated.saved.get(0).style.flatRail);
        new WorkspaceRepository(disk).load();
        assertEquals(1, disk.writes);

        repo.saveCurrent(migrated.current.withStyle(migrated.current.style.withCardMode(1)
                .withRailHidden(true).withRailPosition(false, false, true).withAspectRatio(1.5f)));
        repo.setMenuPreferences(migrated.menuPreferences.withPowerOverlay(true));
        repo.setImeWidthCompat("keyboard", ImeWidthCompatChoice.ALIGN_WIDTH);
        repo.setPortraitChoice("missing", WorkspaceLibrary.PortraitChoice.PORTRAIT);
        repo.setAutoImportRecentApps(true);
        repo.rename("preset", "编辑后");
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(mode, reopened.menuPreferences.screenOnMode);
        assertEquals(gestures, reopened.desktopGestures);
        assertEquals(flatCurrent, reopened.current.style.flatRail);
        assertEquals(flatSaved, reopened.saved.get(0).style.flatRail);
        assertEquals(WorkspaceStyle.CARDS_DEFAULT, reopened.saved.get(0).style.cardMode);
        assertEquals("preset", reopened.saved.get(0).id);
        for (WorkspaceDefinition def : Arrays.asList(reopened.current, reopened.saved.get(0))) {
            WorkspaceCard group = def.cards.get(0);
            assertEquals("split", group.id);
            assertEquals(2, group.apps.size());
            assertEquals("missing/missing.Main", group.apps.get(0).id);
            assertEquals("b/b.Main", group.focusedWindowId);
        }
    }

    @Test public void developmentSchemasMigrateWithoutLosingIndependentSettings() throws Exception {
        for (ScreenOnMode mode : ScreenOnMode.values()) {
            JSONObject sleep = developmentFixture(25);
            JSONObject menu = sleep.getJSONObject("menuPreferences");
            menu.remove("keepScreenOn");
            menu.put("screenOnMode", mode.name());
            verifyMigration(sleep, mode, DesktopGestures.OFF, false, false);
        }
        for (boolean flat : new boolean[]{false, true}) {
            JSONObject rail = developmentFixture(25);
            rail.getJSONObject("current").getJSONObject("style").put("flatRail", flat);
            rail.getJSONArray("saved").getJSONObject(0).getJSONObject("style").put("flatRail", !flat);
            rail.getJSONObject("menuPreferences").put("keepScreenOn", true);
            verifyMigration(rail, ScreenOnMode.ALWAYS, DesktopGestures.OFF, flat, !flat);
        }
        for (DesktopGestures mode : DesktopGestures.values()) {
            if (mode.hasGlobal()) continue;
            verifyMigration(developmentFixture(26).put("desktopGestures", mode.name()),
                    ScreenOnMode.PRIMARY, mode, false, false);
        }
        JSONObject combined = developmentFixture(25);
        JSONObject menu = combined.getJSONObject("menuPreferences");
        menu.remove("keepScreenOn");
        menu.put("screenOnMode", "VISIBLE");
        combined.getJSONObject("current").getJSONObject("style").put("flatRail", true);
        combined.getJSONArray("saved").getJSONObject(0).getJSONObject("style").put("flatRail", false);
        verifyMigration(combined.put("desktopGestures", "BOTH"), ScreenOnMode.VISIBLE, DesktopGestures.THREE, true, false);
    }

    private void rejectWithoutWriting(JSONObject source) throws Exception {
        Disk disk = new Disk();
        String before = disk.document = source.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertThrows(IOException.class, repo::load);
        assertThrows(IOException.class, () -> repo.setDesktopGestures(DesktopGestures.THREE));
        assertEquals(0, disk.writes);
        assertEquals(before, disk.document);
    }

    @Test public void ambiguousOrDamagedSchemasAreNeverRewritten() throws Exception {
        rejectWithoutWriting(developmentFixture(25));
        rejectWithoutWriting(developmentFixture(26));
        JSONObject missingGesture = developmentFixture(26);
        missingGesture.getJSONObject("current").getJSONObject("style").put("flatRail", true);
        missingGesture.getJSONArray("saved").getJSONObject(0).getJSONObject("style").put("flatRail", false);
        rejectWithoutWriting(missingGesture);
        for (Object invalid : new Object[]{1, "UNKNOWN", JSONObject.NULL}) {
            JSONObject sleep = developmentFixture(25);
            sleep.getJSONObject("menuPreferences").remove("keepScreenOn");
            sleep.getJSONObject("menuPreferences").put("screenOnMode", invalid);
            rejectWithoutWriting(sleep);
        }
        rejectWithoutWriting(developmentFixture(26).put("desktopGestures", "BOTH"));
        JSONObject conflicting = developmentFixture(25);
        conflicting.getJSONObject("menuPreferences").put("screenOnMode", "ALWAYS");
        rejectWithoutWriting(conflicting);
        for (int version : new int[]{25, 27}) {
            for (boolean saved : new boolean[]{false, true}) {
                for (Object invalid : new Object[]{null, "true", 1, JSONObject.NULL}) {
                    JSONObject root = developmentFixture(version);
                    JSONObject currentStyle = root.getJSONObject("current").getJSONObject("style");
                    JSONObject savedStyle = root.getJSONArray("saved").getJSONObject(0).getJSONObject("style");
                    currentStyle.put("flatRail", true);
                    savedStyle.put("flatRail", false);
                    (saved ? savedStyle : currentStyle).put("flatRail", invalid);
                    rejectWithoutWriting(root);
                }
            }
        }
        for (Object version : new Object[]{WorkspaceCodec.SCHEMA_VERSION + 1, "28", 28.5, 4294967324L}) {
            rejectWithoutWriting(developmentFixture(27).put("schemaVersion", version));
        }
        // Ambiguous schema 22 lacking both imeWidthCompat and workspaceMode must fail without writing.
        JSONObject ambiguous22 = developmentFixture(22);
        ambiguous22.remove("imeWidthCompat");
        rejectWithoutWriting(ambiguous22);
        // Ambiguous schema 23 lacking both topRail and workspaceMode must fail without writing.
        JSONObject ambiguous23 = developmentFixture(23);
        ambiguous23.getJSONObject("current").getJSONObject("style").remove("topRail");
        rejectWithoutWriting(ambiguous23);
        // Schema 28 missing workspaceMode must fail without writing.
        JSONObject missingMode28 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        missingMode28.getJSONObject("menuPreferences").remove("workspaceMode");
        rejectWithoutWriting(missingMode28);

        // Schema 30 missing or invalid floatingHub must fail without writing.
        JSONObject missingHub30 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        missingHub30.getJSONObject("menuPreferences").remove("floatingHub");
        rejectWithoutWriting(missingHub30);

        JSONObject noMenuHub30 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        noMenuHub30.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("actions", new org.json.JSONArray().put("DOCK"));
        rejectWithoutWriting(noMenuHub30);

        // Schema 31 missing or invalid appPicker must fail without writing.
        JSONObject missingPicker31 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        missingPicker31.getJSONObject("menuPreferences").remove("appPicker");
        rejectWithoutWriting(missingPicker31);

        JSONObject badFavorite31 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        badFavorite31.getJSONObject("menuPreferences").getJSONObject("appPicker")
                .put("favoriteApps", new org.json.JSONArray().put("not-a-key"));
        rejectWithoutWriting(badFavorite31);

        JSONObject incompleteSections31 = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        incompleteSections31.getJSONObject("menuPreferences").getJSONObject("appPicker")
                .put("sectionOrder", new org.json.JSONArray().put("COMBOS").put("RECENT"));
        rejectWithoutWriting(incompleteSections31);
    }

    @Test public void schema32MigratesFloatingHubAndPersistsCustomConfig() throws Exception {
        JSONObject v32 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]"))), 32);
        Disk disk = new Disk();
        disk.document = v32.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT, migrated.menuPreferences.floatingHub);
        assertEquals(cn.paperfly.workbench.model.AppPickerPreferences.DEFAULT, migrated.menuPreferences.appPicker);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        cn.paperfly.workbench.model.FloatingHubConfig custom = cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT
                .toggleAction(cn.paperfly.workbench.model.FloatingHubConfig.Action.DOCK)
                .withIdleStyle(cn.paperfly.workbench.model.FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE)
                .withPosition(true, 0.52f);
        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(custom));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(custom, reloaded.menuPreferences.floatingHub);
    }

    @Test public void schema34MigratesLegacyTwoActionFloatingHubWithoutOverridingCustomOrV35Removal() throws Exception {
        // 1. Legacy v34 untouched default [MENU, SWITCH_MODE] migrates once to [MENU, SWITCH_MODE, ADD_APP].
        JSONObject v34LegacyDefault = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]"))), 34);
        v34LegacyDefault.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("actions", new org.json.JSONArray().put("MENU").put("SWITCH_MODE"));
        Disk disk = new Disk();
        disk.document = v34LegacyDefault.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v34LegacyDefault.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT_ACTIONS, migrated.menuPreferences.floatingHub.actions);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        // 2. Legacy v34 custom choice [MENU, DOCK] is preserved untouched.
        JSONObject v34Custom = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]"))), 34);
        v34Custom.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("actions", new org.json.JSONArray().put("MENU").put("DOCK"));
        Disk customDisk = new Disk();
        customDisk.document = v34Custom.toString();
        WorkspaceLibrary customLoaded = new WorkspaceRepository(customDisk).load();
        assertEquals(Arrays.asList(
                cn.paperfly.workbench.model.FloatingHubConfig.Action.MENU,
                cn.paperfly.workbench.model.FloatingHubConfig.Action.DOCK),
                customLoaded.menuPreferences.floatingHub.actions);

        // 3. Explicit removal of ADD_APP in schema 35 persists [MENU, SWITCH_MODE] across reloads.
        cn.paperfly.workbench.model.FloatingHubConfig removedAdd = migrated.menuPreferences.floatingHub
                .toggleAction(cn.paperfly.workbench.model.FloatingHubConfig.Action.ADD_APP);
        assertEquals(Arrays.asList(
                cn.paperfly.workbench.model.FloatingHubConfig.Action.MENU,
                cn.paperfly.workbench.model.FloatingHubConfig.Action.SWITCH_MODE), removedAdd.actions);
        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(removedAdd));
        Disk reloadedDisk = new Disk();
        reloadedDisk.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(reloadedDisk).load();
        assertEquals(removedAdd.actions, reloaded.menuPreferences.floatingHub.actions);
    }
    @Test public void schema27MigratesParallelLayoutsPersistsRatiosAndProtectsSavedRecipes() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\",\"c/.Main\",\"d/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-parallel", "办公组合");
        JSONObject schema27 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 27);
        assertFalse(schema27.has("parallelLayouts"));

        Disk disk = new Disk();
        disk.document = schema27.toString();
        java.util.Map<Integer, String> legacyPresets = new java.util.LinkedHashMap<>();
        legacyPresets.put(3, "THREE_BOTTOM_MAIN");
        legacyPresets.put(4, "INVALID_LEGACY_PRESET");
        disk.legacyParallel = legacyPresets;

        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(schema27.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals("THREE_BOTTOM_MAIN", migrated.parallelLayouts.presetFor(3));
        assertNull(migrated.parallelLayouts.presetFor(4));

        ParallelLayoutPreferences custom = migrated.parallelLayouts
                .withPreset(2, "PAIR_TOP_BOTTOM")
                .withPreset(4, "FOUR_GRID")
                .withFractions("THREE_BOTTOM_MAIN", new float[]{0.44f, 0.31f, 0.5f, 2f / 3f, 2f / 3f})
                .withFractions("FOUR_GRID", new float[]{0.38f, 0.62f, 0.34f, 2f / 3f, 2f / 3f})
                .withFractions("FOUR_TOP_THREE", new float[]{0.25f, 0.36f, 0.5f, 0.72f, 2f / 3f});
        String beforeFailure = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setParallelLayouts(custom));
        assertEquals(beforeFailure, disk.document);
        assertEquals("THREE_BOTTOM_MAIN", repo.load().parallelLayouts.presetFor(3));

        disk.fail = false;
        repo.setParallelLayouts(custom);
        repo.saveCurrent(migrated.current);

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(custom, reopened.parallelLayouts);
        assertEquals("PAIR_TOP_BOTTOM", reopened.parallelLayouts.presetFor(2));
        assertEquals("THREE_BOTTOM_MAIN", reopened.parallelLayouts.presetFor(3));
        assertEquals("FOUR_GRID", reopened.parallelLayouts.presetFor(4));
        assertArrayEquals(new float[]{0.44f, 0.31f, 0.5f, 2f / 3f, 2f / 3f},
                reopened.parallelLayouts.fractionsFor("THREE_BOTTOM_MAIN"), 0.0001f);
        assertArrayEquals(new float[]{0.38f, 0.62f, 0.34f, 2f / 3f, 2f / 3f},
                reopened.parallelLayouts.fractionsFor("FOUR_GRID"), 0.0001f);
        assertArrayEquals(new float[]{0.25f, 0.36f, 0.5f, 0.72f, 2f / 3f},
                reopened.parallelLayouts.fractionsFor("FOUR_TOP_THREE"), 0.0001f);
        assertEquals(saved.id, reopened.saved.get(0).id);
        assertEquals(4, reopened.saved.get(0).cards.size());

        // Corrupt parallelLayouts documents must be rejected without rewriting the file.
        String validDoc = disk.document;
        JSONObject missingLayouts = new JSONObject(validDoc);
        missingLayouts.remove("parallelLayouts");
        JSONObject badTileCountKey = new JSONObject(validDoc);
        badTileCountKey.getJSONObject("parallelLayouts").getJSONObject("presets").put("5", "FOUR_GRID");
        JSONObject mismatchedPreset = new JSONObject(validDoc);
        mismatchedPreset.getJSONObject("parallelLayouts").getJSONObject("presets").put("3", "FOUR_GRID");
        JSONObject badFractionLen = new JSONObject(validDoc);
        badFractionLen.getJSONObject("parallelLayouts").getJSONObject("fractions")
                .put("FOUR_GRID", new org.json.JSONArray().put(0.5).put(0.5));
        JSONObject badFractionType = new JSONObject(validDoc);
        badFractionType.getJSONObject("parallelLayouts").getJSONObject("fractions")
                .put("FOUR_GRID", new org.json.JSONArray().put("0.5").put(0.5).put(0.5).put(0.66).put(0.66));
        JSONObject outOfRange = new JSONObject(validDoc);
        outOfRange.getJSONObject("parallelLayouts").getJSONObject("fractions")
                .put("FOUR_GRID", new org.json.JSONArray().put(0.95).put(0.5).put(0.5).put(0.66).put(0.66));
        JSONObject invertedTri = new JSONObject(validDoc);
        invertedTri.getJSONObject("parallelLayouts").getJSONObject("fractions")
                .put("THREE_COLUMNS", new org.json.JSONArray().put(0.50).put(0.5).put(0.5).put(0.52).put(0.66));

        for (JSONObject bad : Arrays.asList(missingLayouts, badTileCountKey, mismatchedPreset,
                badFractionLen, badFractionType, outOfRange, invertedTri)) {
            rejectWithoutWriting(bad);
        }
    }

    @Test public void parallelVisibleCardsAndAtomicSwapPersistAndIgnoreCorruptLegacyOnCurrentSchema() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\",\"c/.Main\",\"d/.Main\",\"e/.Main\"]");
        java.util.List<WorkspaceCard> cards = seed.current.cards;
        java.util.List<String> threeVisible = Arrays.asList(cards.get(0).id, cards.get(1).id, cards.get(2).id);
        WorkspaceDefinition withVisible = seed.current.withOptions(
                seed.current.options.parallelVisibleCards(threeVisible));

        Disk disk = new Disk();
        disk.document = codec.encode(seed.withCurrent(withVisible));
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary loaded = repo.load();
        assertEquals(threeVisible, loaded.current.options.parallelVisibleCards);

        // Saved recipes strip session-only parallelVisibleCards.
        WorkspaceDefinition recipe = repo.saveAs(loaded.current, "五应用组合");
        assertTrue(recipe.options.parallelVisibleCards.isEmpty());
        assertEquals(threeVisible, repo.load().current.options.parallelVisibleCards);

        // Removing a card prunes it from parallelVisibleCards automatically.
        WorkspaceDefinition pruned = loaded.current.withCards(Arrays.asList(cards.get(0), cards.get(2), cards.get(4)));
        assertEquals(Arrays.asList(cards.get(0).id, cards.get(2).id), pruned.options.parallelVisibleCards);

        // Atomic swap commit: failure must preserve BOTH old card order and old parallelLayouts.
        java.util.List<WorkspaceCard> swappedCards = Arrays.asList(cards.get(1), cards.get(2), cards.get(0), cards.get(3), cards.get(4));
        WorkspaceDefinition swappedCurrent = loaded.current.withCards(swappedCards)
                .withOptions(loaded.current.options.parallelVisibleCards(
                        Arrays.asList(cards.get(1).id, cards.get(2).id, cards.get(0).id)));
        ParallelLayoutPreferences mirroredLayouts = loaded.parallelLayouts
                .withPreset(3, "THREE_RIGHT_MAIN")
                .withFractions("THREE_RIGHT_MAIN", new float[]{0.64f, 0.35f, 0.5f, 2f / 3f, 2f / 3f});
        String beforeAtomicFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.saveCurrentAndParallelLayouts(swappedCurrent, mirroredLayouts));
        assertEquals(beforeAtomicFail, disk.document);
        WorkspaceLibrary afterFailReload = new WorkspaceRepository(disk).load();
        assertEquals(cards.get(0).id, afterFailReload.current.cards.get(0).id);
        assertNull(afterFailReload.parallelLayouts.presetFor(3));

        // Atomic swap commit succeeds together when disk recovers.
        disk.fail = false;
        repo.saveCurrentAndParallelLayouts(swappedCurrent, mirroredLayouts);
        WorkspaceLibrary afterSuccessReload = new WorkspaceRepository(disk).load();
        assertEquals(cards.get(1).id, afterSuccessReload.current.cards.get(0).id);
        assertEquals(Arrays.asList(cards.get(1).id, cards.get(2).id, cards.get(0).id),
                afterSuccessReload.current.options.parallelVisibleCards);
        assertEquals("THREE_RIGHT_MAIN", afterSuccessReload.parallelLayouts.presetFor(3));
        assertArrayEquals(new float[]{0.64f, 0.35f, 0.5f, 2f / 3f, 2f / 3f},
                afterSuccessReload.parallelLayouts.fractionsFor("THREE_RIGHT_MAIN"), 0.0001f);

        // Valid current document must NOT touch legacy parallel preferences even if legacy storage throws.
        String validCurrentSchema = disk.document;
        WorkspaceStorage throwingLegacyStorage = new WorkspaceStorage() {
            @Override public String read() { return validCurrentSchema; }
            @Override public void write(String document) {}
            @Override public String legacyComponents() { return "[]"; }
            @Override public java.util.Map<Integer, String> legacyParallelPresets() {
                throw new ClassCastException("Corrupt legacy preference type");
            }
        };
        WorkspaceLibrary cleanReload = new WorkspaceRepository(throwingLegacyStorage).load();
        assertEquals("THREE_RIGHT_MAIN", cleanReload.parallelLayouts.presetFor(3));

        // Corrupt parallelVisibleCards (unknown card ID / non-string / too many) must be rejected without writing.
        JSONObject unknownCard = new JSONObject(validCurrentSchema);
        unknownCard.getJSONObject("current").getJSONObject("options")
                .put("parallelVisibleCards", new org.json.JSONArray().put("nonexistent-card"));
        JSONObject nonStringVisible = new JSONObject(validCurrentSchema);
        nonStringVisible.getJSONObject("current").getJSONObject("options")
                .put("parallelVisibleCards", new org.json.JSONArray().put(123));
        JSONObject missingVisibleField = new JSONObject(validCurrentSchema);
        missingVisibleField.getJSONObject("current").getJSONObject("options").remove("parallelVisibleCards");
        for (JSONObject bad : Arrays.asList(unknownCard, nonStringVisible, missingVisibleField)) {
            rejectWithoutWriting(bad);
        }

        // Actively importing recent apps clears stale parallelVisibleCards so imported apps lead the parallel view;
        // empty import leaves parallelVisibleCards untouched.
        WorkspaceDefinition noImport = cn.paperfly.workbench.model.RecentWorkspace.merge(
                afterSuccessReload.current, Collections.emptyList());
        assertEquals(afterSuccessReload.current.options.parallelVisibleCards, noImport.options.parallelVisibleCards);
        WorkspaceDefinition imported = repo.enterRecent(Arrays.asList("f/.Main", "g/.Main"));
        assertTrue(imported.options.parallelVisibleCards.isEmpty());
        assertEquals("f/f.Main", imported.cards.get(0).apps.get(0).component);
        assertEquals("g/g.Main", imported.cards.get(1).apps.get(0).component);
    }
    @Test public void schema29MenusKeepV2ModesScenesAndSavedIdentitiesAcrossFailedWrites() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition recipe = seed.current.named("recipe-id", "双窗");
        ScenePreset scene = new ScenePreset("mine", "测试", ScenePreset.Kind.GAME, 2, 63, seed.current.cards);
        WorkspaceLibrary before = seed.withSaved(Collections.singletonList(recipe))
                .withScenes(new SceneLibrary(Collections.singletonList(scene), scene, Collections.emptyMap()))
                .withMenuPreferences(seed.menuPreferences.withWorkspaceMode(WorkspaceMode.WORKBENCH_WINDOWS));
        JSONObject old = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(before)), 29);
        Disk disk = new Disk();
        disk.document = old.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        MenuPreferences menu = repo.load().menuPreferences;
        assertTrue(menu.parallelMenusPinned);
        assertEquals(MenuPreferences.DockPosition.DEFAULT, menu.dockPosition);
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, menu.workspaceMode);
        MenuPreferences moved = new MenuPreferences(false, true, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.VISIBLE, false, new MenuPreferences.DockPosition(true, 730), false);
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(moved));
        assertEquals(menu, repo.load().menuPreferences);
        disk.fail = false;
        repo.setMenuPreferences(moved);
        repo.setMenuPreferences(moved.withWorkspaceMode(WorkspaceMode.PC_DESKTOP)
                .withRailKeepActive(true).withPowerOverlay(true).withTouchGesturesEnabled(false)
                .withScreenOnMode(ScreenOnMode.ALWAYS).withWorkspaceFullscreen(false));
        WorkspaceLibrary loaded = new WorkspaceRepository(disk).load();
        assertFalse(loaded.menuPreferences.parallelMenusPinned);
        assertEquals(moved.dockPosition, loaded.menuPreferences.dockPosition);
        assertEquals(WorkspaceMode.PC_DESKTOP, loaded.menuPreferences.workspaceMode);
        assertEquals(scene.id, loaded.scenes.active.id);
        assertEquals(scene.id, loaded.scenes.saved.get(0).id);
        assertEquals(recipe.id, loaded.saved.get(0).id);
        assertEquals(recipe.cards.get(1).id, loaded.current.cards.get(1).id);
    }

    @Test public void damagedParallelControlFieldsDoNotOverwriteTheSource() throws Exception {
        String valid = codec.encode(codec.migrateLegacy("[]"));
        for (String key : Arrays.asList("parallelDockRight", "parallelDockHeightPermille", "parallelMenusPinned")) {
            for (Object bad : Arrays.asList(null, "true", -1, 1001, 0.1, JSONObject.NULL)) {
                JSONObject broken = new JSONObject(valid);
                broken.getJSONObject("menuPreferences").put(key, bad);
                rejectWithoutWriting(broken);
            }
        }
    }

    @Test public void schema31MigratesNotificationChoicesOffWithoutChangingSavedWindows() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"example.chat/.Main\",\"other/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-chat", "聊天");
        JSONObject legacy = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 31);
        assertFalse(legacy.getJSONObject("menuPreferences").has("notificationTargets"));
        Disk disk = new Disk();
        disk.document = legacy.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(legacy.toString(), disk.document);
        disk.fail = false;
        WorkspaceLibrary loaded = repo.load();
        assertEquals(NotificationTargets.NONE, loaded.menuPreferences.notificationTargets);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        NotificationTargets.Target owner = new NotificationTargets.Target("example.chat", 0);
        NotificationTargets.Target clone = new NotificationTargets.Target("example.chat", 10);
        NotificationTargets both = NotificationTargets.NONE.with(owner, true).with(clone, true);
        MenuPreferences enabled = loaded.menuPreferences.withNotificationTargets(both);
        assertNotEquals(enabled, loaded.menuPreferences);
        String before = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(enabled));
        assertEquals(before, disk.document);
        assertEquals(NotificationTargets.NONE, repo.load().menuPreferences.notificationTargets);
        disk.fail = false;
        repo.setMenuPreferences(enabled);
        repo.setMenuPreferences(repo.load().menuPreferences.withWorkspaceFullscreen(true).withRailKeepActive(true)
                .withWorkspaceMode(WorkspaceMode.PARALLEL).withPowerOverlay(true));
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(both, reopened.menuPreferences.notificationTargets);
        assertEquals(saved.id, reopened.saved.get(0).id);
        assertEquals(saved.cards.get(0).id, reopened.saved.get(0).cards.get(0).id);
        assertEquals(seed.current.cards.get(0).focusedWindowId, reopened.current.cards.get(0).focusedWindowId);
        assertFalse(new JSONObject(disk.document).getJSONArray("saved").toString().contains("notificationTargets"));
        repo.setMenuPreferences(reopened.menuPreferences.withNotificationTargets(both.with(owner, false)));
        assertEquals(Collections.singleton(clone),
                new WorkspaceRepository(disk).load().menuPreferences.notificationTargets.enabled());
    }

    @Test public void invalidNotificationIdentityNeverEnablesAnotherUserOrOverwritesStorage() throws Exception {
        NotificationTargets selected = NotificationTargets.NONE.with(new NotificationTargets.Target("example.chat", 10), true);
        String json = codec.encode(codec.migrateLegacy("[]").withMenuPreferences(
                MenuPreferences.DEFAULT.withNotificationTargets(selected)));
        JSONObject missing = new JSONObject(json);
        missing.getJSONObject("menuPreferences").remove("notificationTargets");
        rejectWithoutWriting(missing);
        JSONObject duplicate = new JSONObject(json);
        org.json.JSONArray targets = duplicate.getJSONObject("menuPreferences").getJSONArray("notificationTargets");
        targets.put(targets.getJSONObject(0));
        rejectWithoutWriting(duplicate);
        for (Object user : new Object[]{null, -1, 1.25, "0", JSONObject.NULL, 4294967296L}) {
            JSONObject invalid = new JSONObject(json);
            invalid.getJSONObject("menuPreferences").getJSONArray("notificationTargets").getJSONObject(0).put("userId", user);
            rejectWithoutWriting(invalid);
        }
        for (Object pkg : new Object[]{null, "", "example.chat/.Main", "bad::name", 123, JSONObject.NULL}) {
            JSONObject invalid = new JSONObject(json);
            invalid.getJSONObject("menuPreferences").getJSONArray("notificationTargets").getJSONObject(0).put("packageName", pkg);
            rejectWithoutWriting(invalid);
        }
        rejectWithoutWriting(new JSONObject(json).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1));
    }

    @Test public void schema30MigratesCustomizationAndGlobalGesturesWithIsolationAndProtection() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition savedRecipe = seed.current.named("saved-v30", "保留组合");
        WorkspaceLibrary base = seed.withSaved(Collections.singletonList(savedRecipe))
                .withMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.OPEN_CANVAS));
        JSONObject schema30 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(base)), 30);
        assertFalse(schema30.getJSONObject("menuPreferences").has("menuSlots"));
        assertFalse(schema30.getJSONObject("current").getJSONObject("style").has("customPortraitRailDp"));

        // Schema 30 must reject global desktop gesture scope and unexpected menuSlots / custom rail fields.
        rejectWithoutWriting(new JSONObject(schema30.toString()).put("desktopGestures", DesktopGestures.GLOBAL_CORNER.name()));
        JSONObject badSlots30 = new JSONObject(schema30.toString());
        badSlots30.getJSONObject("menuPreferences").put("menuSlots", new JSONObject());
        rejectWithoutWriting(badSlots30);
        JSONObject badCustom30 = new JSONObject(schema30.toString());
        badCustom30.getJSONObject("current").getJSONObject("style").put("cardMode", WorkspaceStyle.CARDS_CUSTOM);
        rejectWithoutWriting(badCustom30);

        // Migrate schema 30 cleanly to schema 31 with default MenuSlots and custom rail defaults.
        Disk disk = new Disk();
        disk.document = schema30.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(schema30.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(cn.paperfly.workbench.model.MenuSlots.DEFAULT, migrated.menuPreferences.slots);
        assertEquals(WorkspaceMode.OPEN_CANVAS, migrated.menuPreferences.workspaceMode);
        assertEquals(savedRecipe.id, migrated.saved.get(0).id);

        // Persist custom MenuSlots, custom rail dimensions, and global gestures without mutating saved recipes.
        cn.paperfly.workbench.model.MenuSlots customSlots = cn.paperfly.workbench.model.MenuSlots.DEFAULT
                .withStageHero(0, cn.paperfly.workbench.model.MenuSlotAction.WORKSPACE_FULLSCREEN)
                .withStageHero(1, cn.paperfly.workbench.model.MenuSlotAction.DOCK_VISIBLE)
                .withPhoneSideAction(cn.paperfly.workbench.model.MenuSlotAction.BACK_APP);
        WorkspaceStyle customStyle = migrated.current.style
                .withCardMode(WorkspaceStyle.CARDS_CUSTOM)
                .withCustomRailDimension(false, true, 128)
                .withCustomRailDimension(false, false, 184)
                .withCustomRailDimension(true, true, 108)
                .withCustomRailDimension(true, false, 140)
                .withFlatRail(true);
        repo.setMenuPreferences(migrated.menuPreferences.withSlots(customSlots));
        repo.setDesktopGestures(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH);
        repo.saveCurrent(migrated.current.withStyle(customStyle));

        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(customSlots, reopened.menuPreferences.slots);
        assertEquals(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, reopened.desktopGestures);
        assertEquals(WorkspaceStyle.CARDS_CUSTOM, reopened.current.style.cardMode);
        assertEquals(128, reopened.current.style.customPortraitRailDp);
        assertEquals(184, reopened.current.style.customLandscapeRailDp);
        assertEquals(108, reopened.current.style.customPortraitHorizontalRailDp);
        assertEquals(140, reopened.current.style.customLandscapeHorizontalRailDp);
        assertTrue(reopened.current.style.flatRail);
        assertEquals(savedRecipe.id, reopened.saved.get(0).id);
        assertEquals(WorkspaceStyle.CARDS_DEFAULT, reopened.saved.get(0).style.cardMode);

        // Corrupt schema 31 fields or future schema version must never overwrite the source.
        String valid31 = disk.document;
        JSONObject missingSlots31 = new JSONObject(valid31);
        missingSlots31.getJSONObject("menuPreferences").remove("menuSlots");
        JSONObject badAction31 = new JSONObject(valid31);
        badAction31.getJSONObject("menuPreferences").getJSONObject("menuSlots").put("stageHeroLeft", "BOGUS");
        JSONObject missingCustomDp = new JSONObject(valid31);
        missingCustomDp.getJSONObject("current").getJSONObject("style").remove("customPortraitRailDp");
        JSONObject futureVersion = new JSONObject(valid31).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        for (JSONObject bad : Arrays.asList(missingSlots31, badAction31, missingCustomDp, futureVersion)) {
            rejectWithoutWriting(bad);
        }
    }

    @Test public void historicalV1Schemas28To30MigrateCleanlyWhileMalformedV2AndUnauthorizedScopesFail() throws Exception {
        // Historical 1.x schema 28 (global corner allowed, global pinch rejected, no workspaceMode/scenes).
        JSONObject v1Schema28Off = developmentFixture(27).put("schemaVersion", 28);
        v1Schema28Off.getJSONObject("menuPreferences").put("parallelMode", true);
        v1Schema28Off.put("desktopGestures", DesktopGestures.OFF.name());
        Disk disk28Off = new Disk();
        disk28Off.document = v1Schema28Off.toString();
        WorkspaceLibrary migrated28Off = new WorkspaceRepository(disk28Off).load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk28Off.document).getInt("schemaVersion"));
        assertEquals(WorkspaceMode.PARALLEL, migrated28Off.menuPreferences.workspaceMode);
        assertEquals(DesktopGestures.OFF, migrated28Off.desktopGestures);
        assertEquals(SceneLibrary.EMPTY, migrated28Off.scenes);
        assertEquals(cn.paperfly.workbench.model.MenuSlots.DEFAULT, migrated28Off.menuPreferences.slots);
        assertEquals("preset", migrated28Off.saved.get(0).id);

        JSONObject v1Schema28GlobalCorner = developmentFixture(27).put("schemaVersion", 28)
                .put("desktopGestures", DesktopGestures.ALL_GLOBAL_CORNER.name());
        Disk disk28Corner = new Disk();
        disk28Corner.document = v1Schema28GlobalCorner.toString();
        WorkspaceLibrary migrated28Corner = new WorkspaceRepository(disk28Corner).load();
        assertEquals(WorkspaceMode.STAGE, migrated28Corner.menuPreferences.workspaceMode);
        assertEquals(DesktopGestures.ALL_GLOBAL_CORNER, migrated28Corner.desktopGestures);
        rejectWithoutWriting(developmentFixture(27).put("schemaVersion", 28)
                .put("desktopGestures", DesktopGestures.ALL_GLOBAL_PINCH.name()));

        // Historical 1.x schema 28 dock preview and layout preview migrate without granting global scope.
        JSONObject v1DockPreview28 = developmentFixture(27).put("schemaVersion", 28)
                .put("desktopGestures", DesktopGestures.ALL.name());
        v1DockPreview28.getJSONObject("menuPreferences")
                .put("parallelDockRight", true).put("parallelDockHeightPermille", 640);
        Disk disk28Dock = new Disk();
        disk28Dock.document = v1DockPreview28.toString();
        WorkspaceLibrary migrated28Dock = new WorkspaceRepository(disk28Dock).load();
        assertEquals(new MenuPreferences.DockPosition(true, 640), migrated28Dock.menuPreferences.dockPosition);
        assertEquals(DesktopGestures.ALL, migrated28Dock.desktopGestures);
        rejectWithoutWriting(new JSONObject(v1DockPreview28.toString())
                .put("desktopGestures", DesktopGestures.ALL_GLOBAL_CORNER.name()));

        JSONObject v1LayoutPreview28 = developmentFixture(27).put("schemaVersion", 28)
                .put("desktopGestures", DesktopGestures.THREE.name())
                .put("parallelLayouts", new JSONObject()
                        .put("presets", new JSONObject().put("2", "PAIR_TOP_BOTTOM"))
                        .put("fractions", new JSONObject()));
        v1LayoutPreview28.getJSONObject("current").getJSONObject("options")
                .put("parallelVisibleCards", new org.json.JSONArray().put("split"));
        v1LayoutPreview28.getJSONArray("saved").getJSONObject(0).getJSONObject("options")
                .put("parallelVisibleCards", new org.json.JSONArray());
        Disk disk28Layout = new Disk();
        disk28Layout.document = v1LayoutPreview28.toString();
        WorkspaceLibrary migrated28Layout = new WorkspaceRepository(disk28Layout).load();
        assertEquals("PAIR_TOP_BOTTOM", migrated28Layout.parallelLayouts.presetFor(2));
        assertEquals(Collections.singletonList("split"), migrated28Layout.current.options.parallelVisibleCards);
        rejectWithoutWriting(new JSONObject(v1LayoutPreview28.toString())
                .put("desktopGestures", DesktopGestures.ALL_GLOBAL_CORNER.name()));

        // Historical 1.x schema 29 (global corner and global pinch allowed, no workspaceMode/scenes).
        JSONObject v1Schema29 = developmentFixture(27).put("schemaVersion", 29)
                .put("desktopGestures", DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH.name());
        Disk disk29 = new Disk();
        disk29.document = v1Schema29.toString();
        WorkspaceLibrary migrated29 = new WorkspaceRepository(disk29).load();
        assertEquals(WorkspaceMode.STAGE, migrated29.menuPreferences.workspaceMode);
        assertEquals(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, migrated29.desktopGestures);
        assertEquals(SceneLibrary.EMPTY, migrated29.scenes);

        // Historical 1.x schema 29 pinned preview preserves pinned/dock without granting global scope.
        JSONObject v1PinnedPreview29 = developmentFixture(27).put("schemaVersion", 29)
                .put("desktopGestures", DesktopGestures.ALL.name());
        v1PinnedPreview29.getJSONObject("menuPreferences")
                .put("parallelMenusPinned", false)
                .put("parallelDockRight", true)
                .put("parallelDockHeightPermille", 200);
        Disk disk29Pinned = new Disk();
        disk29Pinned.document = v1PinnedPreview29.toString();
        WorkspaceLibrary migrated29Pinned = new WorkspaceRepository(disk29Pinned).load();
        assertFalse(migrated29Pinned.menuPreferences.parallelMenusPinned);
        assertEquals(new MenuPreferences.DockPosition(true, 200), migrated29Pinned.menuPreferences.dockPosition);
        rejectWithoutWriting(new JSONObject(v1PinnedPreview29.toString())
                .put("desktopGestures", DesktopGestures.ALL_GLOBAL_CORNER.name()));

        // Historical 1.x schema 30 (dock position present, NO parallelLayouts / parallelMenusPinned / workspaceMode / scenes).
        JSONObject v1Schema30 = developmentFixture(27).put("schemaVersion", 30)
                .put("desktopGestures", DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH.name());
        v1Schema30.getJSONObject("menuPreferences")
                .put("parallelMode", true)
                .put("parallelDockRight", true)
                .put("parallelDockHeightPermille", 885);
        Disk disk30 = new Disk();
        disk30.document = v1Schema30.toString();
        disk30.legacyParallel = Collections.singletonMap(4, "FOUR_LEFT_MAIN");
        WorkspaceLibrary migrated30 = new WorkspaceRepository(disk30).load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk30.document).getInt("schemaVersion"));
        assertEquals(WorkspaceMode.PARALLEL, migrated30.menuPreferences.workspaceMode);
        assertTrue(migrated30.menuPreferences.parallelMenusPinned);
        assertEquals(new MenuPreferences.DockPosition(true, 885), migrated30.menuPreferences.dockPosition);
        assertEquals("FOUR_LEFT_MAIN", migrated30.parallelLayouts.presetFor(4));
        assertEquals(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, migrated30.desktopGestures);
        assertEquals(SceneLibrary.EMPTY, migrated30.scenes);
        assertEquals("preset", migrated30.saved.get(0).id);

        // Strict rejections: malformed 2.0 documents, malformed 1.x schema 30, and unauthorized 2.0 global scopes.
        JSONObject v2Schema28 = developmentFixture(28);
        rejectWithoutWriting(new JSONObject(v2Schema28.toString())
                .put("desktopGestures", DesktopGestures.GLOBAL_CORNER.name()));
        rejectWithoutWriting(new JSONObject(v2Schema28.toString())
                .put("scenes", new JSONObject().put("saved", new org.json.JSONArray())
                        .put("active", JSONObject.NULL).put("crops", new JSONObject())));

        JSONObject v2Schema29 = developmentFixture(29);
        JSONObject v2Schema29MissingMode = new JSONObject(v2Schema29.toString());
        v2Schema29MissingMode.getJSONObject("menuPreferences").remove("workspaceMode");
        rejectWithoutWriting(v2Schema29MissingMode);
        JSONObject v2Schema29MissingScenes = new JSONObject(v2Schema29.toString());
        v2Schema29MissingScenes.remove("scenes");
        rejectWithoutWriting(v2Schema29MissingScenes);
        rejectWithoutWriting(new JSONObject(v2Schema29.toString())
                .put("desktopGestures", DesktopGestures.GLOBAL_CORNER.name()));
        rejectWithoutWriting(new JSONObject(v2Schema29.toString())
                .put("desktopGestures", DesktopGestures.GLOBAL_PINCH.name()));

        JSONObject v2Schema30 = developmentFixture(30);
        JSONObject v2Schema30MissingMode = new JSONObject(v2Schema30.toString());
        v2Schema30MissingMode.getJSONObject("menuPreferences").remove("workspaceMode");
        rejectWithoutWriting(v2Schema30MissingMode);
        JSONObject v2Schema30MissingScenes = new JSONObject(v2Schema30.toString());
        v2Schema30MissingScenes.remove("scenes");
        rejectWithoutWriting(v2Schema30MissingScenes);
        rejectWithoutWriting(new JSONObject(v2Schema30.toString())
                .put("desktopGestures", DesktopGestures.GLOBAL_CORNER.name()));
        rejectWithoutWriting(new JSONObject(v2Schema30.toString())
                .put("desktopGestures", DesktopGestures.GLOBAL_PINCH.name()));

        JSONObject v1Schema30MissingDock = developmentFixture(27).put("schemaVersion", 30);
        rejectWithoutWriting(v1Schema30MissingDock);
        JSONObject v1Schema30UnexpectedPinned = new JSONObject(v1Schema30.toString());
        v1Schema30UnexpectedPinned.getJSONObject("menuPreferences").put("parallelMenusPinned", true);
        rejectWithoutWriting(v1Schema30UnexpectedPinned);
        JSONObject v1Schema30UnexpectedLayouts = new JSONObject(v1Schema30.toString())
                .put("parallelLayouts", new JSONObject().put("presets", new JSONObject()).put("fractions", new JSONObject()));
        rejectWithoutWriting(v1Schema30UnexpectedLayouts);
    }

    private JSONObject historicalV1(int version, boolean slots, boolean dimensions) throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"draft/.Main\"]");
        AppTarget a = new AppTarget("a/.Main"), b = new AppTarget("b/.Main");
        WorkspaceCard split = new WorkspaceCard("split", Arrays.asList(a, b), b.component);
        WorkspaceStyle style = WorkspaceStyle.DEFAULT;
        if (dimensions) style = style.withCardMode(WorkspaceStyle.CARDS_CUSTOM)
                .withCustomRailDimension(false, true, 128);
        WorkspaceDefinition saved = new WorkspaceDefinition("saved", "阅读", Collections.singletonList(split), style);
        MenuSlots custom = MenuSlots.DEFAULT.withPhoneSideAction(MenuSlotAction.BACK_APP);
        seed = seed.withSaved(Collections.singletonList(saved))
                .withMenuPreferences(MenuPreferences.DEFAULT.withParallelMode(true)
                        .withParallelMenusPinned(false).withSlots(custom))
                .withDesktopGestures(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH)
                .withParallelLayouts(ParallelLayoutPreferences.fromLegacyPresets(
                        Collections.singletonMap(2, "PAIR_TOP_BOTTOM")));
        JSONObject root = new JSONObject(codec.encode(seed));
        JSONObject menu = root.getJSONObject("menuPreferences");
        JSONObject customSlots = menu.getJSONObject("menuSlots");
        cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(root, dimensions ? 31 : 30);
        root.remove("scenes");
        menu.remove("workspaceMode");
        if (slots) menu.put("menuSlots", customSlots);
        else menu.remove("menuSlots");
        root.put("desktopGestures", seed.desktopGestures.name());
        return root.put("schemaVersion", version);
    }

    @Test public void historicalV1Schemas31To33PreserveDraftSplitAndSettingsAfterRetryAndRestart() throws Exception {
        for (JSONObject old : Arrays.asList(historicalV1(31, false, false), historicalV1(32, true, false),
                historicalV1(32, false, true), historicalV1(33, true, true))) {
            boolean slots = old.getJSONObject("menuPreferences").has("menuSlots");
            boolean dimensions = old.getJSONObject("current").getJSONObject("style").has("customPortraitRailDp");
            String original = old.toString();
            Disk disk = new Disk();
            disk.document = original;
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            disk.fail = true;
            assertThrows(IOException.class, repo::load);
            assertEquals(original, disk.document);
            disk.fail = false;
            repo.load();
            assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
            WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
            assertEquals(1, disk.writes);
            assertEquals("draft/draft.Main", reopened.current.cards.get(0).focusedWindowId);
            WorkspaceDefinition saved = reopened.saved.get(0);
            assertEquals("saved", saved.id);
            assertEquals("阅读", saved.name);
            assertEquals(1, saved.cards.size());
            WorkspaceCard split = saved.cards.get(0);
            assertEquals("split", split.id);
            assertEquals(2, split.apps.size());
            assertEquals("a/a.Main", split.apps.get(0).component);
            assertEquals("b/b.Main", split.focusedWindowId);
            assertEquals(dimensions, saved.style.cardMode == WorkspaceStyle.CARDS_CUSTOM);
            if (dimensions) assertEquals(128, saved.style.customPortraitRailDp);
            assertEquals(WorkspaceMode.PARALLEL, reopened.menuPreferences.workspaceMode);
            assertFalse(reopened.menuPreferences.parallelMenusPinned);
            assertEquals(slots ? MenuSlotAction.BACK_APP : MenuSlots.DEFAULT.phoneSideAction,
                    reopened.menuPreferences.slots.phoneSideAction);
            assertEquals("PAIR_TOP_BOTTOM", reopened.parallelLayouts.presets.get(2));
            assertEquals(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, reopened.desktopGestures);
            assertEquals(NotificationTargets.NONE, reopened.menuPreferences.notificationTargets);
            assertEquals(FloatingHubConfig.DEFAULT, reopened.menuPreferences.floatingHub);
            assertTrue(reopened.scenes.saved.isEmpty());
            assertTrue(reopened.scenes.crops.isEmpty());
            assertNull(reopened.scenes.active);
        }
    }

    @Test public void historicalV1RejectsMixedOrIncompleteSchemasWithoutWriting() throws Exception {
        for (int version = 31; version <= 33; version++) {
            JSONObject old = historicalV1(version, version >= 32, version == 33);
            rejectWithoutWriting(new JSONObject(old.toString()).put("scenes", new JSONObject()));
            for (String key : Arrays.asList("workspaceMode", "notificationTargets", "floatingHub")) {
                JSONObject mixed = new JSONObject(old.toString());
                mixed.getJSONObject("menuPreferences").put(key,
                        new JSONObject(codec.encode(codec.migrateLegacy("[]"))).getJSONObject("menuPreferences").get(key));
                rejectWithoutWriting(mixed);
            }
        }
        rejectWithoutWriting(historicalV1(31, true, false));
        rejectWithoutWriting(historicalV1(32, false, false));
        rejectWithoutWriting(historicalV1(32, true, true));
        rejectWithoutWriting(historicalV1(33, false, true));
        JSONObject damaged = historicalV1(33, true, true);
        damaged.getJSONArray("saved").getJSONObject(0).getJSONObject("style").remove("customPortraitRailDp");
        rejectWithoutWriting(damaged);
        rejectWithoutWriting(historicalV1(34, true, true));
    }

    @Test public void schema33MigratesAppPickerPreferencesAndPersistsCustomLayout() throws Exception {
        JSONObject v33 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]"))), 33);
        Disk disk = new Disk();
        disk.document = v33.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.AppPickerPreferences.DEFAULT, migrated.menuPreferences.appPicker);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        cn.paperfly.workbench.model.AppPickerPreferences custom = cn.paperfly.workbench.model.AppPickerPreferences.DEFAULT
                .moveSection(cn.paperfly.workbench.model.AppPickerPreferences.Section.RECENT, -1)
                .withComboStyle(cn.paperfly.workbench.model.AppPickerPreferences.ComboStyle.CARD)
                .withLibraryLayout(cn.paperfly.workbench.model.AppPickerPreferences.LibraryLayout.ALPHA_SECTIONS)
                .withGridDensity(cn.paperfly.workbench.model.AppPickerPreferences.GridDensity.COMPACT)
                .withSortOrder(cn.paperfly.workbench.model.AppPickerPreferences.SortOrder.INSTALLED)
                .toggleFavorite("0:com.example.alpha/.Main")
                .toggleFavorite("999:com.example.clone/.Main");
        repo.setMenuPreferences(migrated.menuPreferences.withAppPicker(custom));

        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(custom, reloaded.menuPreferences.appPicker);
    }

    @Test public void lowerSchemasRejectNewerMenuPreferenceFieldsAndNullsWithoutWriting() throws Exception {
        JSONObject current = new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]")));
        JSONObject currentMenu = current.getJSONObject("menuPreferences");
        Object notificationTargetsVal = currentMenu.get("notificationTargets");
        Object floatingHubVal = currentMenu.get("floatingHub");
        Object appPickerVal = currentMenu.get("appPicker");

        // v31 must reject notificationTargets, floatingHub, and appPicker (valid or JSONObject.NULL).
        JSONObject v31 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 31);
        for (Object[] pair : new Object[][]{
                {"notificationTargets", notificationTargetsVal},
                {"floatingHub", floatingHubVal},
                {"appPicker", appPickerVal}}) {
            JSONObject bad = new JSONObject(v31.toString());
            bad.getJSONObject("menuPreferences").put((String) pair[0], pair[1]);
            rejectWithoutWriting(bad);
            JSONObject badNull = new JSONObject(v31.toString());
            badNull.getJSONObject("menuPreferences").put((String) pair[0], JSONObject.NULL);
            rejectWithoutWriting(badNull);
        }

        // v32 must reject floatingHub and appPicker (valid or JSONObject.NULL).
        JSONObject v32 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 32);
        for (Object[] pair : new Object[][]{
                {"floatingHub", floatingHubVal},
                {"appPicker", appPickerVal}}) {
            JSONObject bad = new JSONObject(v32.toString());
            bad.getJSONObject("menuPreferences").put((String) pair[0], pair[1]);
            rejectWithoutWriting(bad);
            JSONObject badNull = new JSONObject(v32.toString());
            badNull.getJSONObject("menuPreferences").put((String) pair[0], JSONObject.NULL);
            rejectWithoutWriting(badNull);
        }

        // v33 must reject appPicker and defaultWorkspaceMode (valid or JSONObject.NULL).
        JSONObject v33 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 33);
        for (Object[] pair : new Object[][]{
                {"appPicker", appPickerVal},
                {"defaultWorkspaceMode", WorkspaceMode.STAGE.name()}}) {
            JSONObject bad33 = new JSONObject(v33.toString());
            bad33.getJSONObject("menuPreferences").put((String) pair[0], pair[1]);
            rejectWithoutWriting(bad33);
            JSONObject bad33Null = new JSONObject(v33.toString());
            bad33Null.getJSONObject("menuPreferences").put((String) pair[0], JSONObject.NULL);
            rejectWithoutWriting(bad33Null);
        }

        // v34 must reject defaultWorkspaceMode (valid or JSONObject.NULL).
        JSONObject v34 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 34);
        JSONObject bad34 = new JSONObject(v34.toString());
        bad34.getJSONObject("menuPreferences").put("defaultWorkspaceMode", WorkspaceMode.PARALLEL.name());
        rejectWithoutWriting(bad34);
        JSONObject bad34Null = new JSONObject(v34.toString());
        bad34Null.getJSONObject("menuPreferences").put("defaultWorkspaceMode", JSONObject.NULL);
        rejectWithoutWriting(bad34Null);

        // v35 must reject defaultWorkspaceMode (valid or JSONObject.NULL).
        JSONObject v35 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 35);
        JSONObject bad35 = new JSONObject(v35.toString());
        bad35.getJSONObject("menuPreferences").put("defaultWorkspaceMode", WorkspaceMode.PARALLEL.name());
        rejectWithoutWriting(bad35);
        JSONObject bad35Null = new JSONObject(v35.toString());
        bad35Null.getJSONObject("menuPreferences").put("defaultWorkspaceMode", JSONObject.NULL);
        rejectWithoutWriting(bad35Null);

        // v33-v36 must reject floatingHub.quickSwitchModes (valid or JSONObject.NULL).
        for (int ver = 33; ver <= 36; ver++) {
            JSONObject oldDoc = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), ver);
            JSONObject badQuick = new JSONObject(oldDoc.toString());
            badQuick.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("quickSwitchModes", new org.json.JSONArray().put("STAGE").put("PARALLEL"));
            rejectWithoutWriting(badQuick);
            JSONObject badQuickNull = new JSONObject(oldDoc.toString());
            badQuickNull.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("quickSwitchModes", JSONObject.NULL);
            rejectWithoutWriting(badQuickNull);
        }

        // v33-v38 must reject floatingHub.switchModeBehavior (valid or JSONObject.NULL).
        for (int ver = 33; ver <= 38; ver++) {
            JSONObject oldDoc = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), ver);
            JSONObject badBehavior = new JSONObject(oldDoc.toString());
            badBehavior.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("switchModeBehavior", "PICKER_MENU");
            rejectWithoutWriting(badBehavior);
            JSONObject badBehaviorNull = new JSONObject(oldDoc.toString());
            badBehaviorNull.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("switchModeBehavior", JSONObject.NULL);
            rejectWithoutWriting(badBehaviorNull);
        }

        // v33-v39 must reject floatingHub.actions containing RAIL_ACTIVE (introduced in v40).
        for (int ver = 33; ver <= 39; ver++) {
            JSONObject oldDoc = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), ver);
            JSONObject badAction = new JSONObject(oldDoc.toString());
            badAction.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("actions", new org.json.JSONArray().put("MENU").put("RAIL_ACTIVE"));
            rejectWithoutWriting(badAction);
        }

        // v33-v41 must reject floatingHub.placement (valid or JSONObject.NULL, introduced in v42).
        for (int ver = 33; ver <= 41; ver++) {
            JSONObject oldDoc = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), ver);
            JSONObject badPlacement = new JSONObject(oldDoc.toString());
            badPlacement.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("placement", "BOTTOM_RIGHT");
            rejectWithoutWriting(badPlacement);
            JSONObject badPlacementNull = new JSONObject(oldDoc.toString());
            badPlacementNull.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                    .put("placement", JSONObject.NULL);
            rejectWithoutWriting(badPlacementNull);
        }

        // Current schema (v42) must reject JSONObject.NULL for non-nullable menu fields without overwriting.
        for (String key : Arrays.asList("notificationTargets", "floatingHub", "appPicker", "deepPressDrag")) {
            JSONObject badNull = new JSONObject(current.toString());
            badNull.getJSONObject("menuPreferences").put(key, JSONObject.NULL);
            rejectWithoutWriting(badNull);
        }

        // v37 must reject deepPressDrag (valid or JSONObject.NULL).
        JSONObject v37 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(current.toString()), 37);
        JSONObject bad37 = new JSONObject(v37.toString());
        bad37.getJSONObject("menuPreferences").put("deepPressDrag",
                new JSONObject().put("enabled", true).put("holdDurationMs", 900));
        rejectWithoutWriting(bad37);
        JSONObject bad37Null = new JSONObject(v37.toString());
        bad37Null.getJSONObject("menuPreferences").put("deepPressDrag", JSONObject.NULL);
        rejectWithoutWriting(bad37Null);
    }

    @Test public void schema34MigratesDefaultWorkspaceModeAndPersistsFixedOrFollowLast() throws Exception {
        JSONObject v34 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(codec.migrateLegacy("[\"a/.Main\"]"))), 34);
        Disk disk = new Disk();
        disk.document = v34.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertNull(migrated.menuPreferences.defaultWorkspaceMode);
        assertEquals(migrated.menuPreferences.workspaceMode, migrated.menuPreferences.effectiveInitialWorkspaceMode());
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        // Persist fixed default mode distinct from last active workspaceMode.
        MenuPreferences fixed = migrated.menuPreferences
                .withWorkspaceMode(WorkspaceMode.PARALLEL)
                .withDefaultWorkspaceMode(WorkspaceMode.STAGE);
        assertEquals(WorkspaceMode.STAGE, fixed.effectiveInitialWorkspaceMode());
        repo.setMenuPreferences(fixed);

        Disk freshFixed = new Disk();
        freshFixed.document = disk.document;
        WorkspaceLibrary reloadedFixed = new WorkspaceRepository(freshFixed).load();
        assertEquals(WorkspaceMode.PARALLEL, reloadedFixed.menuPreferences.workspaceMode);
        assertEquals(WorkspaceMode.STAGE, reloadedFixed.menuPreferences.defaultWorkspaceMode);
        assertEquals(WorkspaceMode.STAGE, reloadedFixed.menuPreferences.effectiveInitialWorkspaceMode());

        // Switching back to follow-last persists JSONObject.NULL cleanly.
        MenuPreferences followLast = reloadedFixed.menuPreferences.withDefaultWorkspaceMode(null);
        assertEquals(WorkspaceMode.PARALLEL, followLast.effectiveInitialWorkspaceMode());
        repo.setMenuPreferences(followLast);

        Disk freshFollow = new Disk();
        freshFollow.document = disk.document;
        WorkspaceLibrary reloadedFollow = new WorkspaceRepository(freshFollow).load();
        assertNull(reloadedFollow.menuPreferences.defaultWorkspaceMode);
        assertEquals(WorkspaceMode.PARALLEL, reloadedFollow.menuPreferences.effectiveInitialWorkspaceMode());

        // Failure protection: missing field, wrong type, unknown mode name, or future schema must be rejected without writing.
        JSONObject valid35 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid35.toString());
        missing.getJSONObject("menuPreferences").remove("defaultWorkspaceMode");
        rejectWithoutWriting(missing);

        JSONObject wrongType = new JSONObject(valid35.toString());
        wrongType.getJSONObject("menuPreferences").put("defaultWorkspaceMode", 123);
        rejectWithoutWriting(wrongType);

        JSONObject unknownEnum = new JSONObject(valid35.toString());
        unknownEnum.getJSONObject("menuPreferences").put("defaultWorkspaceMode", "NON_EXISTENT_MODE");
        rejectWithoutWriting(unknownEnum);

        JSONObject future = new JSONObject(valid35.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema36MigratesFloatingHubQuickSwitchModesAndPersistsCustomCycle() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-quick", "常备组合");
        JSONObject v36 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 36);
        assertFalse(v36.getJSONObject("menuPreferences").getJSONObject("floatingHub").has("quickSwitchModes"));

        Disk disk = new Disk();
        disk.document = v36.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v36.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT_QUICK_SWITCH_MODES,
                migrated.menuPreferences.floatingHub.quickSwitchModes);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-quick", migrated.saved.get(0).id);
        assertEquals("常备组合", migrated.saved.get(0).name);

        cn.paperfly.workbench.model.FloatingHubConfig custom = migrated.menuPreferences.floatingHub
                .withQuickSwitchModes(Arrays.asList(WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.ONE_STEP));
        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(custom));

        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(custom, reloaded.menuPreferences.floatingHub);
        assertEquals(1, reloaded.saved.size());
        assertEquals("saved-quick", reloaded.saved.get(0).id);
        assertEquals("常备组合", reloaded.saved.get(0).name);

        // Corruption and future schema protection
        JSONObject valid37 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid37.toString());
        missing.getJSONObject("menuPreferences").getJSONObject("floatingHub").remove("quickSwitchModes");
        rejectWithoutWriting(missing);

        JSONObject nullField = new JSONObject(valid37.toString());
        nullField.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("quickSwitchModes", JSONObject.NULL);
        rejectWithoutWriting(nullField);

        JSONObject tooFew = new JSONObject(valid37.toString());
        tooFew.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("quickSwitchModes", new org.json.JSONArray().put("STAGE"));
        rejectWithoutWriting(tooFew);

        JSONObject duplicate = new JSONObject(valid37.toString());
        duplicate.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("quickSwitchModes", new org.json.JSONArray().put("STAGE").put("STAGE"));
        rejectWithoutWriting(duplicate);

        JSONObject unknown = new JSONObject(valid37.toString());
        unknown.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("quickSwitchModes", new org.json.JSONArray().put("STAGE").put("NO_SUCH_MODE"));
        rejectWithoutWriting(unknown);
    }

    @Test public void schema37MigratesDeepPressDragAndPersistsChangesWithValidation() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-grab", "聊天工作台");
        JSONObject v37 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 37);
        assertFalse(v37.getJSONObject("menuPreferences").has("deepPressDrag"));

        Disk disk = new Disk();
        disk.document = v37.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v37.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.DeepPressDragConfig.DEFAULT, migrated.menuPreferences.deepPressDrag);
        assertTrue(migrated.menuPreferences.deepPressDrag.enabled);
        assertEquals(900, migrated.menuPreferences.deepPressDrag.holdDurationMs);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-grab", migrated.saved.get(0).id);

        cn.paperfly.workbench.model.DeepPressDragConfig custom =
                new cn.paperfly.workbench.model.DeepPressDragConfig(false, 1200);
        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(migrated.menuPreferences.withDeepPressDrag(custom)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withDeepPressDrag(custom));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(custom, reloaded.menuPreferences.deepPressDrag);
        assertEquals("saved-grab", reloaded.saved.get(0).id);

        JSONObject valid38 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid38.toString());
        missing.getJSONObject("menuPreferences").remove("deepPressDrag");
        rejectWithoutWriting(missing);

        JSONObject badBool = new JSONObject(valid38.toString());
        badBool.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").put("enabled", "yes");
        rejectWithoutWriting(badBool);

        JSONObject tooShort = new JSONObject(valid38.toString());
        tooShort.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").put("holdDurationMs", 100);
        rejectWithoutWriting(tooShort);

        JSONObject tooLong = new JSONObject(valid38.toString());
        tooLong.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").put("holdDurationMs", 5000);
        rejectWithoutWriting(tooLong);

        JSONObject future = new JSONObject(valid38.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema38MigratesFloatingHubSwitchModeBehaviorAndPersistsChoice() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-switch", "工作台组合");
        JSONObject v38 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 38);
        assertFalse(v38.getJSONObject("menuPreferences").getJSONObject("floatingHub").has("switchModeBehavior"));

        Disk disk = new Disk();
        disk.document = v38.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v38.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.SwitchModeBehavior.QUICK_SWITCH,
                migrated.menuPreferences.floatingHub.switchModeBehavior);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-switch", migrated.saved.get(0).id);

        cn.paperfly.workbench.model.FloatingHubConfig picker = migrated.menuPreferences.floatingHub
                .withSwitchModeBehavior(cn.paperfly.workbench.model.FloatingHubConfig.SwitchModeBehavior.PICKER_MENU);
        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(picker)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(picker));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(picker, reloaded.menuPreferences.floatingHub);
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.SwitchModeBehavior.PICKER_MENU,
                reloaded.menuPreferences.floatingHub.switchModeBehavior);
        assertEquals("saved-switch", reloaded.saved.get(0).id);

        JSONObject valid39 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid39.toString());
        missing.getJSONObject("menuPreferences").getJSONObject("floatingHub").remove("switchModeBehavior");
        rejectWithoutWriting(missing);

        JSONObject nullField = new JSONObject(valid39.toString());
        nullField.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("switchModeBehavior", JSONObject.NULL);
        rejectWithoutWriting(nullField);

        JSONObject unknown = new JSONObject(valid39.toString());
        unknown.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("switchModeBehavior", "NO_SUCH_MODE");
        rejectWithoutWriting(unknown);

        JSONObject future = new JSONObject(valid39.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema39MigratesAndPersistsFloatingHubRailActiveAction() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-rail-active", "常驻组合");
        JSONObject v39 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 39);
        assertEquals(39, v39.getInt("schemaVersion"));

        Disk disk = new Disk();
        disk.document = v39.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v39.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT, migrated.menuPreferences.floatingHub);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-rail-active", migrated.saved.get(0).id);

        cn.paperfly.workbench.model.FloatingHubConfig withRail = migrated.menuPreferences.floatingHub
                .toggleAction(cn.paperfly.workbench.model.FloatingHubConfig.Action.RAIL_ACTIVE);
        assertTrue(withRail.contains(cn.paperfly.workbench.model.FloatingHubConfig.Action.RAIL_ACTIVE));
        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(withRail)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(withRail));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(withRail, reloaded.menuPreferences.floatingHub);
        assertTrue(reloaded.menuPreferences.floatingHub.contains(
                cn.paperfly.workbench.model.FloatingHubConfig.Action.RAIL_ACTIVE));
        assertEquals("saved-rail-active", reloaded.saved.get(0).id);

        // Downgrading a v40+ document containing RAIL_ACTIVE to v39 strips the new action cleanly.
        JSONObject downgraded39 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(disk.document), 39);
        org.json.JSONArray downgradedActions = downgraded39.getJSONObject("menuPreferences")
                .getJSONObject("floatingHub").getJSONArray("actions");
        for (int i = 0; i < downgradedActions.length(); i++) {
            assertNotEquals("RAIL_ACTIVE", downgradedActions.getString(i));
        }

        // Corruption and future schema protection on latest schema.
        JSONObject validLatest = new JSONObject(disk.document);
        JSONObject unknownAction = new JSONObject(validLatest.toString());
        unknownAction.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("actions", new org.json.JSONArray().put("MENU").put("NO_SUCH_ACTION"));
        rejectWithoutWriting(unknownAction);

        JSONObject tooMany = new JSONObject(validLatest.toString());
        tooMany.getJSONObject("menuPreferences").getJSONObject("floatingHub")
                .put("actions", new org.json.JSONArray()
                        .put("MENU").put("SWITCH_MODE").put("ADD_APP").put("RAIL_ACTIVE").put("FULLSCREEN"));
        rejectWithoutWriting(tooMany);

        JSONObject future = new JSONObject(validLatest.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema40MigratesHyperLandscapeVerticalAndValidatesFormat() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-game", "游戏多开");
        JSONObject v40 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 40);
        assertFalse(v40.getJSONObject("menuPreferences").has("hyperLandscapeVertical"));

        // v40 must reject unexpected hyperLandscapeVertical field
        JSONObject bad40 = new JSONObject(v40.toString());
        bad40.getJSONObject("menuPreferences").put("hyperLandscapeVertical", true);
        rejectWithoutWriting(bad40);

        Disk disk = new Disk();
        disk.document = v40.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v40.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.menuPreferences.hyperLandscapeVertical);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-game", migrated.saved.get(0).id);

        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class,
                () -> repo.setMenuPreferences(migrated.menuPreferences.withHyperLandscapeVertical(true)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withHyperLandscapeVertical(true));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertTrue(reloaded.menuPreferences.hyperLandscapeVertical);
        assertEquals("saved-game", reloaded.saved.get(0).id);

        JSONObject valid41 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid41.toString());
        missing.getJSONObject("menuPreferences").remove("hyperLandscapeVertical");
        rejectWithoutWriting(missing);

        JSONObject badType = new JSONObject(valid41.toString());
        badType.getJSONObject("menuPreferences").put("hyperLandscapeVertical", "yes");
        rejectWithoutWriting(badType);

        JSONObject future = new JSONObject(valid41.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema41MigratesFloatingHubPlacementAndPersistsChoice() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-pos", "胶囊位置组合");
        JSONObject v41 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 41);
        assertEquals(41, v41.getInt("schemaVersion"));
        assertFalse(v41.getJSONObject("menuPreferences").getJSONObject("floatingHub").has("placement"));

        Disk disk = new Disk();
        disk.document = v41.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v41.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.Placement.AUTO,
                migrated.menuPreferences.floatingHub.placement);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-pos", migrated.saved.get(0).id);
        assertEquals("胶囊位置组合", migrated.saved.get(0).name);

        cn.paperfly.workbench.model.FloatingHubConfig bottomRight = migrated.menuPreferences.floatingHub
                .withPlacement(cn.paperfly.workbench.model.FloatingHubConfig.Placement.BOTTOM_RIGHT);
        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(bottomRight)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(bottomRight));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(bottomRight, reloaded.menuPreferences.floatingHub);
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.Placement.BOTTOM_RIGHT,
                reloaded.menuPreferences.floatingHub.placement);
        assertEquals("saved-pos", reloaded.saved.get(0).id);

        cn.paperfly.workbench.model.FloatingHubConfig freeEdge = reloaded.menuPreferences.floatingHub
                .withPlacementAndPosition(cn.paperfly.workbench.model.FloatingHubConfig.Placement.FREE_EDGE, true, 0.52f);
        repo.setMenuPreferences(reloaded.menuPreferences.withFloatingHub(freeEdge));
        Disk freshFree = new Disk();
        freshFree.document = disk.document;
        WorkspaceLibrary reloadedFree = new WorkspaceRepository(freshFree).load();
        assertEquals(freeEdge, reloadedFree.menuPreferences.floatingHub);
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.Placement.FREE_EDGE,
                reloadedFree.menuPreferences.floatingHub.placement);
        assertTrue(reloadedFree.menuPreferences.floatingHub.dockedRight);
        assertEquals(0.52f, reloadedFree.menuPreferences.floatingHub.verticalFraction, 0.0005f);

        JSONObject valid42 = new JSONObject(disk.document);
        JSONObject missing = new JSONObject(valid42.toString());
        missing.getJSONObject("menuPreferences").getJSONObject("floatingHub").remove("placement");
        rejectWithoutWriting(missing);

        JSONObject nullField = new JSONObject(valid42.toString());
        nullField.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("placement", JSONObject.NULL);
        rejectWithoutWriting(nullField);

        JSONObject unknown = new JSONObject(valid42.toString());
        unknown.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("placement", "CENTER_FLOATING");
        rejectWithoutWriting(unknown);

        JSONObject wrongType = new JSONObject(valid42.toString());
        wrongType.getJSONObject("menuPreferences").getJSONObject("floatingHub").put("placement", 2);
        rejectWithoutWriting(wrongType);

        JSONObject future = new JSONObject(valid42.toString()).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void schema42MigratesFloatingHubEnlargeActionAndRejectsOlderSchemaUse() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-enlarge", "工作台组合");
        JSONObject v42 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 42);
        assertEquals(42, v42.getInt("schemaVersion"));

        Disk disk = new Disk();
        disk.document = v42.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v42.toString(), disk.document);
        disk.fail = false;

        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(cn.paperfly.workbench.model.FloatingHubConfig.DEFAULT, migrated.menuPreferences.floatingHub);
        assertEquals(1, migrated.saved.size());
        assertEquals("saved-enlarge", migrated.saved.get(0).id);

        cn.paperfly.workbench.model.FloatingHubConfig withEnlarge = migrated.menuPreferences.floatingHub
                .toggleAction(cn.paperfly.workbench.model.FloatingHubConfig.Action.ENLARGE);
        assertTrue(withEnlarge.contains(cn.paperfly.workbench.model.FloatingHubConfig.Action.ENLARGE));

        String beforeFail = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(withEnlarge)));
        assertEquals(beforeFail, disk.document);
        disk.fail = false;

        repo.setMenuPreferences(migrated.menuPreferences.withFloatingHub(withEnlarge));
        Disk fresh = new Disk();
        fresh.document = disk.document;
        WorkspaceLibrary reloaded = new WorkspaceRepository(fresh).load();
        assertEquals(withEnlarge, reloaded.menuPreferences.floatingHub);
        assertTrue(reloaded.menuPreferences.floatingHub.contains(cn.paperfly.workbench.model.FloatingHubConfig.Action.ENLARGE));
        assertEquals("saved-enlarge", reloaded.saved.get(0).id);

        // Downgrading a v43 document containing ENLARGE to v42 strips the new action cleanly.
        JSONObject downgraded42 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(disk.document), 42);
        org.json.JSONArray downgradedActions = downgraded42.getJSONObject("menuPreferences")
                .getJSONObject("floatingHub").getJSONArray("actions");
        for (int i = 0; i < downgradedActions.length(); i++) {
            assertNotEquals("ENLARGE", downgradedActions.getString(i));
        }

        // Schema 42 must reject the v43 ENLARGE action cleanly without overwriting disk.
        JSONObject badV42 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(disk.document), 43);
        badV42.put("schemaVersion", 42);
        rejectWithoutWriting(badV42);

        JSONObject future = new JSONObject(disk.document).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        rejectWithoutWriting(future);
    }

    @Test public void twoFingerDragMigratesWithoutChangingSavedCardsAndRejectsMalformedData() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-drag", "文件");
        JSONObject v43 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))), 43);
        JSONObject old = v43.getJSONObject("menuPreferences").getJSONObject("deepPressDrag");
        old.put("enabled", false).put("holdDurationMs", 1200);
        assertFalse(old.has("twoFingerDrag"));
        Disk disk = new Disk();
        disk.document = v43.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(v43.toString(), disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.menuPreferences.deepPressDrag.twoFingerDrag);
        assertFalse(migrated.menuPreferences.deepPressDrag.enabled);
        assertEquals(1200, migrated.menuPreferences.deepPressDrag.holdDurationMs);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        var both = migrated.menuPreferences.deepPressDrag.withTwoFingerDrag(true);
        assertNotEquals(migrated.menuPreferences.deepPressDrag, both);
        var custom = migrated.menuPreferences.withDeepPressDrag(both.withEnabled(true).withHoldDurationMs(700));
        String before = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(custom));
        assertEquals(before, disk.document);
        disk.fail = false;
        repo.setMenuPreferences(custom);
        WorkspaceLibrary after = new WorkspaceRepository(disk).load();
        assertTrue(after.menuPreferences.deepPressDrag.twoFingerDrag);
        assertEquals(700, after.menuPreferences.deepPressDrag.holdDurationMs);
        assertEquals(seed.current.cards.get(0).id, after.current.cards.get(0).id);
        assertEquals(saved.id, after.saved.get(0).id);
        assertEquals(saved.cards.get(1).id, after.saved.get(0).cards.get(1).id);

        for (Object bad : new Object[]{null, JSONObject.NULL, "true", 1}) {
            JSONObject malformed = new JSONObject(disk.document);
            malformed.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").put("twoFingerDrag", bad);
            rejectWithoutWriting(malformed);
        }
        for (int version = 38; version <= 43; version++) {
            JSONObject legacy = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(disk.document), version);
            legacy.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").put("twoFingerDrag", true);
            rejectWithoutWriting(legacy);
        }
        rejectWithoutWriting(new JSONObject(disk.document).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1));
    }
    @Test public void desktopShortcutsMigrateAndSurviveDraftRecipeAndWriteFailure() throws Exception {
        Disk disk = new Disk();
        disk.document = developmentFixture(43).toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary seed = repo.load();
        assertTrue(seed.desktopShortcuts.pins.isEmpty());
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        DesktopShortcuts added = seed.desktopShortcuts.new Grid(4, 5).add(Arrays.asList(
                new AppTarget("gone/.Main"), new AppTarget("gone/.Alias"), new AppTarget("gone/.Main", 10)));
        DesktopShortcuts moved = added.new Grid(4, 5).move(1, 12);
        String previous = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setDesktopShortcuts(moved));
        assertSame(seed, repo.load());
        assertEquals(previous, disk.document);
        disk.fail = false;
        repo.setDesktopShortcuts(moved);
        repo.saveCurrent(codec.migrateLegacy("[]").current);
        repo.setAutoImportRecentApps(true);
        repo.activate("preset");
        WorkspaceLibrary restored = new WorkspaceRepository(disk).load();
        assertEquals(2, restored.desktopShortcuts.pins.size());
        assertEquals("gone/gone.Main", restored.desktopShortcuts.pins.get(0).app.component);
        assertEquals(10, restored.desktopShortcuts.new Grid(4, 5).at(12).app.userId);
        assertEquals("split", restored.saved.get(0).cards.get(0).id);
        assertEquals(2, restored.saved.get(0).cards.get(0).apps.size());
        assertEquals("split", restored.current.cards.get(0).id);
        assertEquals(2, restored.current.cards.get(0).apps.size());
    }

    @Test public void damagedOrMismatchedDesktopShortcutsCannotOverwriteStorage() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[]");
        DesktopShortcuts shortcuts = DesktopShortcuts.EMPTY.new Grid(2, 3).add(Arrays.asList(
                new AppTarget("a/.Main"), new AppTarget("b/.Main")));
        String encoded = codec.encode(seed.withDesktopShortcuts(shortcuts));
        JSONObject missing = new JSONObject(encoded);
        missing.remove("desktopShortcuts");
        rejectWithoutWriting(missing);
        rejectWithoutWriting(new JSONObject(encoded).put("schemaVersion", 43));
        rejectWithoutWriting(new JSONObject(encoded).put("schemaVersion", 44));
        rejectWithoutWriting(new JSONObject(encoded).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1));
        for (String key : Arrays.asList("row", "column", "userId", "component")) {
            JSONObject malformed = new JSONObject(encoded);
            malformed.getJSONArray("desktopShortcuts").getJSONObject(0).put(key, -1);
            rejectWithoutWriting(malformed);
        }
        JSONObject duplicate = new JSONObject(encoded);
        duplicate.getJSONArray("desktopShortcuts").getJSONObject(1).put("component", "a/.Alias");
        rejectWithoutWriting(duplicate);
        JSONObject occupied = new JSONObject(encoded);
        occupied.getJSONArray("desktopShortcuts").getJSONObject(1).put("row", 0);
        rejectWithoutWriting(occupied);
    }

    @Test public void bothSchema44VariantsUpgradeWithoutLosingPinsGesturesOrSavedGroups() throws Exception {
        for (boolean desktopPreview : new boolean[]{false, true}) {
            JSONObject v44 = developmentFixture(44);
            JSONObject drag = v44.getJSONObject("menuPreferences").getJSONObject("deepPressDrag");
            drag.put("holdDurationMs", 900);
            if (desktopPreview) {
                drag.remove("twoFingerDrag");
                v44.put("desktopShortcuts", new org.json.JSONArray().put(new JSONObject()
                        .put("component", "missing/.Main").put("userId", 10)
                        .put("column", 1).put("row", 2)));
            } else {
                drag.put("twoFingerDrag", true);
            }
            Disk disk = new Disk();
            String original = disk.document = v44.toString();
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            disk.fail = true;
            assertThrows(IOException.class, repo::load);
            assertEquals(original, disk.document);
            disk.fail = false;
            WorkspaceLibrary migrated = repo.load();
            assertEquals(1, disk.writes);
            assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
            assertEquals(!desktopPreview, migrated.menuPreferences.deepPressDrag.twoFingerDrag);
            assertEquals(900, migrated.menuPreferences.deepPressDrag.holdDurationMs);
            assertEquals(desktopPreview ? 1 : 0, migrated.desktopShortcuts.pins.size());
            if (desktopPreview) {
                repo.setMenuPreferences(migrated.menuPreferences.withDeepPressDrag(
                        migrated.menuPreferences.deepPressDrag.withTwoFingerDrag(true)));
            } else {
                repo.setDesktopShortcuts(DesktopShortcuts.EMPTY.new Grid(3, 3).add(
                        Collections.singletonList(new AppTarget("missing/.Main", 10))));
            }
            repo.saveCurrent(codec.migrateLegacy("[]").current);
            WorkspaceLibrary restored = new WorkspaceRepository(disk).load();
            assertTrue(restored.menuPreferences.deepPressDrag.twoFingerDrag);
            assertEquals(1, restored.desktopShortcuts.pins.size());
            DesktopShortcuts.Pin pin = restored.desktopShortcuts.pins.get(0);
            assertEquals("missing/missing.Main", pin.app.component);
            assertEquals(10, pin.app.userId);
            if (desktopPreview) {
                assertEquals(1, pin.column);
                assertEquals(2, pin.row);
            }
            assertTrue(restored.current.cards.isEmpty());
            assertEquals("preset", restored.saved.get(0).id);
            assertEquals("split", restored.saved.get(0).cards.get(0).id);
            assertEquals(2, restored.saved.get(0).cards.get(0).apps.size());
        }
    }

    @Test public void ambiguousOrDamagedSchema44NeverRewritesTheFile() throws Exception {
        JSONObject v44 = developmentFixture(44);
        v44.put("desktopShortcuts", new org.json.JSONArray());
        rejectWithoutWriting(v44);
        v44.remove("desktopShortcuts");
        v44.getJSONObject("menuPreferences").getJSONObject("deepPressDrag").remove("twoFingerDrag");
        rejectWithoutWriting(v44);
        v44.put("desktopShortcuts", new org.json.JSONArray().put(new JSONObject().put("userId", -1)));
        rejectWithoutWriting(v44);
        v44.put("desktopShortcuts", JSONObject.NULL);
        rejectWithoutWriting(v44);
    }

    @Test public void unlimitedCanvasBudgetPersistsAndOlderSchemasDefaultItOff() throws Exception {
        WorkspaceLibrary initial = new WorkspaceRepository(new Disk()).load();
        MenuPreferences enabled = initial.menuPreferences.withUnlimitedCanvasBudget(true);
        String encoded = codec.encode(initial.withMenuPreferences(enabled));
        JSONObject document = new JSONObject(encoded);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, document.getInt("schemaVersion"));
        assertTrue(document.getJSONObject("menuPreferences").getBoolean("unlimitedCanvasBudget"));
        assertTrue(codec.decode(encoded).menuPreferences.unlimitedCanvasBudget);

        JSONObject older = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(document, 45);
        assertEquals(45, older.getInt("schemaVersion"));
        assertFalse(older.getJSONObject("menuPreferences").has("unlimitedCanvasBudget"));
        assertFalse(codec.decode(older.toString()).menuPreferences.unlimitedCanvasBudget);
    }
}
