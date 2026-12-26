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
        String document,legacy="[\"a/.Main\",\"b/.Main\"]";
        java.util.Map<Integer,String> legacyParallel=Collections.emptyMap();
        int writes;boolean fail;
        public String read(){return document;}
        public String legacyComponents(){return legacy;}
        public java.util.Map<Integer,String> legacyParallelPresets(){return legacyParallel;}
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
        for(int badMode:new int[]{-1,4}){
            JSONObject invalid=new JSONObject(disk.document);invalid.getJSONObject("current").getJSONObject("style").put("cardMode",badMode);
            disk.document=invalid.toString();String original=disk.document;
            assertThrows(IOException.class,()->new WorkspaceRepository(disk).load());
            assertEquals(original,disk.document);assertEquals(0,disk.writes);
        }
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

    @Test public void schemaThirtyTwoPersistsUnlimitedCanvasBudgetAndOlderSchemasDefaultItOff() throws Exception {
        WorkspaceLibrary initial = new WorkspaceRepository(new Disk()).load();
        MenuPreferences enabled = initial.menuPreferences
                .withUnlimitedCanvasBudget(true)
                .withScreenOnMode(MenuPreferences.ScreenOnMode.ALWAYS);
        String encoded = codec.encode(initial.withMenuPreferences(enabled));
        JSONObject document = new JSONObject(encoded);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, document.getInt("schemaVersion"));
        assertTrue(document.getJSONObject("menuPreferences").getBoolean("unlimitedCanvasBudget"));
        assertTrue(codec.decode(encoded).menuPreferences.unlimitedCanvasBudget);

        JSONObject v31 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(document, 31);
        assertEquals(31, v31.getInt("schemaVersion"));
        assertFalse(v31.getJSONObject("menuPreferences").has("unlimitedCanvasBudget"));
        WorkspaceLibrary migrated = codec.decode(v31.toString());
        assertFalse(migrated.menuPreferences.unlimitedCanvasBudget);
        assertEquals(MenuPreferences.ScreenOnMode.ALWAYS, migrated.menuPreferences.screenOnMode);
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

        // Invalid or missing imeWidthCompat in schema 22 must fail without overwriting original data.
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

    @Test public void globalScopeNeedsAnExplicitSuccessfulWriteAndCanBeRevoked() throws Exception {
        Disk disk = new Disk();
        disk.document = codec.encode(codec.migrateLegacy("[\"a/.Main\"]").withDesktopGestures(DesktopGestures.ALL));
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertEquals(DesktopGestures.ALL, repo.load().desktopGestures);
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setDesktopGestures(DesktopGestures.ALL_GLOBAL_CORNER));
        assertEquals(DesktopGestures.ALL, repo.load().desktopGestures);
        assertEquals(DesktopGestures.ALL, new WorkspaceRepository(disk).load().desktopGestures);
        disk.fail = false;
        repo.setDesktopGestures(DesktopGestures.ALL_GLOBAL_CORNER);
        WorkspaceRepository reopened = new WorkspaceRepository(disk);
        assertEquals(DesktopGestures.ALL_GLOBAL_CORNER, reopened.load().desktopGestures);
        reopened.setDesktopGestures(DesktopGestures.THREE_PINCH);
        assertEquals(DesktopGestures.THREE_PINCH, new WorkspaceRepository(disk).load().desktopGestures);
    }

    @Test public void upgradingGlobalCornerDoesNotAuthorizePinchWithoutASuccessfulSave() throws Exception {
        Disk disk = new Disk();
        disk.document = developmentFixture(28).put("desktopGestures", "ALL_GLOBAL_CORNER").toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertEquals(DesktopGestures.CORNER, repo.load().desktopGestures.inApps());
        String before = disk.document;
        disk.fail = true;
        DesktopGestures both = DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH;
        assertThrows(IOException.class, () -> repo.setDesktopGestures(both));
        assertEquals(before, disk.document);
        assertEquals(DesktopGestures.CORNER, repo.load().desktopGestures.inApps());
        disk.fail = false;
        repo.setDesktopGestures(both);
        WorkspaceRepository reopened = new WorkspaceRepository(disk);
        assertEquals(DesktopGestures.CORNER_PINCH, reopened.load().desktopGestures.inApps());
        reopened.setDesktopGestures(DesktopGestures.ALL_GLOBAL_PINCH);
        assertEquals(DesktopGestures.PINCH, new WorkspaceRepository(disk).load().desktopGestures.inApps());
        reopened.setDesktopGestures(DesktopGestures.ALL);
        assertEquals(DesktopGestures.OFF, new WorkspaceRepository(disk).load().desktopGestures.inApps());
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

    @Test public void dockPositionMigratesAndSurvivesRetriesAndOtherMenuChanges() throws Exception {
        Disk disk = new Disk();
        disk.document = developmentFixture(27).toString();
        String original = disk.document;
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(original, disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(MenuPreferences.DockPosition.DEFAULT, migrated.menuPreferences.dockPosition);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        MenuPreferences.DockPosition saved = new MenuPreferences.DockPosition(true, 721);
        MenuPreferences updated = new MenuPreferences(false, false, false, true, ScreenOnMode.PRIMARY, false, saved);
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(updated));
        assertEquals(migrated.menuPreferences, repo.load().menuPreferences);
        disk.fail = false;
        repo.setMenuPreferences(updated);
        assertEquals(saved, new WorkspaceRepository(disk).load().menuPreferences.dockPosition);
        repo.setMenuPreferences(updated.withParallelMode(true).withRailKeepActive(true)
                .withWorkspaceFullscreen(true).withTouchGesturesEnabled(false)
                .withScreenOnMode(ScreenOnMode.VISIBLE).withPowerOverlay(true));
        WorkspaceLibrary opened = new WorkspaceRepository(disk).load();
        assertEquals(saved, opened.menuPreferences.dockPosition);
        assertEquals("split", opened.current.cards.get(0).id);
        assertEquals("preset", opened.saved.get(0).id);
        assertEquals(2, opened.saved.get(0).cards.get(0).apps.size());
    }

    @Test public void gestureBuildsKeepScopeAndDefaultDockOnUpgrade() throws Exception {
        for (int version : new int[]{28, 29}) {
            DesktopGestures gestures = version == 28 ? DesktopGestures.ALL_GLOBAL_CORNER
                    : DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH;
            Disk disk = new Disk();
            disk.document = developmentFixture(version).put("desktopGestures", gestures.name()).toString();
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            WorkspaceLibrary migrated = repo.load();
            assertEquals(MenuPreferences.DockPosition.DEFAULT, migrated.menuPreferences.dockPosition);
            assertEquals(gestures, migrated.desktopGestures);
            repo.setMenuPreferences(migrated.menuPreferences.withParallelMode(true));
            assertEquals(gestures, new WorkspaceRepository(disk).load().desktopGestures);
        }
    }

    @Test public void dualButtonPreviewKeepsPositionAndCannotOptIntoGlobalGestures() throws Exception {
        JSONObject preview = developmentFixture(28).put("desktopGestures", "ALL");
        JSONObject menu = preview.getJSONObject("menuPreferences");
        menu.put("parallelDockRight", true);
        rejectWithoutWriting(preview);
        menu.put("parallelDockHeightPermille", 684);
        Disk disk = new Disk();
        disk.document = preview.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(preview.toString(), disk.document);
        disk.fail = false;
        assertEquals(DesktopGestures.ALL, repo.load().desktopGestures);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(new MenuPreferences.DockPosition(true, 684), reopened.menuPreferences.dockPosition);
        assertEquals("split", reopened.current.cards.get(0).id);
        assertEquals(2, reopened.saved.get(0).cards.get(0).apps.size());
        assertEquals(1, disk.writes);
        rejectWithoutWriting(preview.put("desktopGestures", "ALL_GLOBAL_CORNER"));
        rejectWithoutWriting(preview.put("desktopGestures", "ALL_GLOBAL_PINCH"));
    }

    @Test public void pinnedPreviewAndLayoutPreviewMigrateWithoutGrantingGlobalGestures() throws Exception {
        JSONObject pinned = developmentFixture(29);
        pinned.getJSONObject("menuPreferences").put("parallelMenusPinned", false)
                .put("parallelDockRight", true).put("parallelDockHeightPermille", 200);
        JSONObject layout = developmentFixture(31).put("schemaVersion", 28);
        JSONObject menu = layout.getJSONObject("menuPreferences");
        menu.remove("parallelDockRight");
        menu.remove("parallelDockHeightPermille");
        menu.remove("parallelMenusPinned");
        menu.remove("menuSlots");
        layout.getJSONObject("current").getJSONObject("options")
                .put("parallelVisibleCards", new org.json.JSONArray().put("split"));
        layout.getJSONObject("parallelLayouts").getJSONObject("presets").put("2", "PAIR_TOP_BOTTOM");
        for (JSONObject preview : new JSONObject[]{pinned, layout}) {
            Disk disk = new Disk();
            disk.document = preview.put("desktopGestures", "ALL").toString();
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            disk.fail = true;
            assertThrows(IOException.class, repo::load);
            assertEquals(preview.toString(), disk.document);
            disk.fail = false;
            repo.load();
            WorkspaceLibrary opened = new WorkspaceRepository(disk).load();
            assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
            assertEquals(1, disk.writes);
            assertEquals(DesktopGestures.ALL, opened.desktopGestures);
            assertEquals("preset", opened.saved.get(0).id);
            assertEquals(2, opened.saved.get(0).cards.get(0).apps.size());
            if (preview == pinned) {
                assertFalse(opened.menuPreferences.parallelMenusPinned);
                assertEquals(new MenuPreferences.DockPosition(true, 200), opened.menuPreferences.dockPosition);
            } else {
                assertEquals(Collections.singletonList("split"), opened.current.options.parallelVisibleCards);
                assertEquals("PAIR_TOP_BOTTOM", opened.parallelLayouts.presetFor(2));
                assertTrue(opened.menuPreferences.parallelMenusPinned);
            }
            rejectWithoutWriting(preview.put("desktopGestures", "ALL_GLOBAL_CORNER"));
            rejectWithoutWriting(preview.put("desktopGestures", "ALL_GLOBAL_PINCH"));
            preview.put("desktopGestures", "OFF");
        }
        pinned.getJSONObject("menuPreferences").remove("parallelDockRight");
        rejectWithoutWriting(pinned);
        menu.put("parallelDockRight", true).put("parallelDockHeightPermille", 1);
        rejectWithoutWriting(layout);
        rejectWithoutWriting(developmentFixture(28).put("parallelLayouts", new JSONObject()));
    }

    @Test public void schema30KeepsDockAndGestureScopeWhenAddingLayoutsAndMenus() throws Exception {
        JSONObject old = developmentFixture(30).put("desktopGestures", "THREE_GLOBAL_CORNER_GLOBAL_PINCH");
        old.getJSONObject("menuPreferences").put("parallelDockRight", true)
                .put("parallelDockHeightPermille", 885);
        Disk disk = new Disk();
        disk.document = old.toString();
        disk.legacyParallel = Collections.singletonMap(4, "FOUR_LEFT_MAIN");
        WorkspaceLibrary migrated = new WorkspaceRepository(disk).load();
        assertTrue(migrated.menuPreferences.parallelMenusPinned);
        assertEquals(new MenuPreferences.DockPosition(true, 885), migrated.menuPreferences.dockPosition);
        assertEquals("FOUR_LEFT_MAIN", migrated.parallelLayouts.presetFor(4));
        assertEquals(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, migrated.desktopGestures);
    }

    @Test public void invalidDockPositionProtectsOriginalDocument() throws Exception {
        for (Object invalid : new Object[]{null, -1, 1001, 0.2, false, "23", JSONObject.NULL}) {
            JSONObject json = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
            json.getJSONObject("menuPreferences").put("parallelDockHeightPermille", invalid);
            rejectWithoutWriting(json);
        }
        JSONObject json = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
        json.getJSONObject("menuPreferences").put("parallelDockRight", 1);
        rejectWithoutWriting(json);
    }

    @Test public void pinnedMenusMigrateFrom28AndSurviveOtherPreferencesAndRetries() throws Exception {
        JSONObject old = developmentFixture(28);
        old.getJSONObject("menuPreferences").put("parallelDockRight", true)
                .put("parallelDockHeightPermille", 673).put("parallelMode", true);
        Disk disk = new Disk();
        String original = disk.document = old.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(original, disk.document);
        disk.fail = false;
        MenuPreferences migrated = repo.load().menuPreferences;
        assertTrue(migrated.parallelMenusPinned);
        assertTrue(migrated.parallelMode);
        assertEquals(new MenuPreferences.DockPosition(true, 673), migrated.dockPosition);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        MenuPreferences off = migrated.withParallelMenusPinned(false);
        assertNotEquals(migrated, off);
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.setMenuPreferences(off));
        assertEquals(migrated, repo.load().menuPreferences);
        disk.fail = false;
        repo.setMenuPreferences(off);
        assertEquals(off, new WorkspaceRepository(disk).load().menuPreferences);
        repo.setMenuPreferences(off.withParallelMode(false).withWorkspaceFullscreen(true)
                .withScreenOnMode(ScreenOnMode.VISIBLE).withPowerOverlay(true)
                .withRailKeepActive(true).withTouchGesturesEnabled(false));
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertFalse(reopened.menuPreferences.parallelMenusPinned);
        assertEquals(migrated.dockPosition, reopened.menuPreferences.dockPosition);
        assertEquals("split", reopened.current.cards.get(0).id);
        assertEquals("preset", reopened.saved.get(0).id);
        assertEquals(2, reopened.saved.get(0).cards.get(0).apps.size());
    }

    @Test public void invalidPinnedMenusFieldProtectsOriginalDocument() throws Exception {
        for (Object invalid : new Object[]{null, 0, "true", JSONObject.NULL}) {
            JSONObject json = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
            json.getJSONObject("menuPreferences").put("parallelMenusPinned", invalid);
            rejectWithoutWriting(json);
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
            for (int version : new int[]{26, 27, 28}) {
                JSONObject input = developmentFixture(version).put("desktopGestures", mode.name());
                if (mode.pinchScope == DesktopGestures.Scope.GLOBAL
                        || (version < 28 && mode.cornerScope == DesktopGestures.Scope.GLOBAL))
                    rejectWithoutWriting(input);
                else verifyMigration(input, ScreenOnMode.PRIMARY, mode, false, false);
            }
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
        for (Object version : new Object[]{WorkspaceCodec.SCHEMA_VERSION + 1, "28", 28.5, 4294967323L}) {
            rejectWithoutWriting(developmentFixture(WorkspaceCodec.SCHEMA_VERSION).put("schemaVersion", version));
        }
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
    @Test public void schema24DefaultsToPerspectiveAndFlatDraftIsIsolated() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("keep-tilt","工作");
        JSONObject old = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(
                new JSONObject(codec.encode(seed.withSaved(Collections.singletonList(saved)))),24);
        Disk disk = new Disk();
        disk.document = old.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class,repo::load);
        assertEquals(old.toString(),disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.current.style.flatRail);
        WorkspaceStyle flat = new WorkspaceStyle(0,0,0,153,260,.35f,false,0,1,"",0,true,
                WorkspaceStyle.RailEdge.TOP,false,WorkspaceStyle.RailEdge.SIDE,true);
        repo.saveCurrent(migrated.current.withStyle(flat.withCardMode(1).withAspectRatio(1.5f)
                .withRailHidden(true).withRailPosition(false,false,true)));
        WorkspaceLibrary loaded = new WorkspaceRepository(disk).load();
        assertTrue(loaded.current.style.flatRail);
        assertFalse(loaded.saved.get(0).style.flatRail);
        assertEquals(saved.id,loaded.saved.get(0).id);
        assertEquals(seed.current.cards.get(0).id,loaded.current.cards.get(0).id);
        for(Object invalid : new Object[]{null,"true",1}) {
            JSONObject bad = new JSONObject(disk.document);
            bad.getJSONObject("current").getJSONObject("style").put("flatRail",invalid);
            Disk broken = new Disk();
            broken.document = bad.toString();
            assertThrows(IOException.class,()->new WorkspaceRepository(broken).load());
            assertEquals(0,broken.writes);
        }
    }

    @Test public void persistsCustomRailDimensionsAndMigratesLegacySliderWidth() throws Exception {
        WorkspaceLibrary base = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceStyle customStyle = base.current.style
                .withCustomRailDimension(false, true, 128)
                .withCustomRailDimension(false, false, 236)
                .withCustomRailDimension(true, true, 84)
                .withCustomRailDimension(true, false, 132)
                .withFlatRail(true)
                .withPrimaryScale(.85f);
        WorkspaceDefinition savedRecipe = base.current.named("recipe-1", "保留组合")
                .withStyle(base.current.style.withCardMode(WorkspaceStyle.CARDS_COMPACT));
        WorkspaceLibrary written = new WorkspaceLibrary(
                base.current.withStyle(customStyle), Collections.singletonList(savedRecipe));
        WorkspaceLibrary reopened = codec.decode(codec.encode(written));
        assertEquals(WorkspaceStyle.CARDS_CUSTOM, reopened.current.style.cardMode);
        assertEquals(128, reopened.current.style.customPortraitRailDp);
        assertEquals(236, reopened.current.style.customLandscapeRailDp);
        assertEquals(84, reopened.current.style.customPortraitHorizontalRailDp);
        assertEquals(132, reopened.current.style.customLandscapeHorizontalRailDp);
        assertTrue(reopened.current.style.flatRail);
        assertEquals(.85f, reopened.current.style.primaryScale, .001f);
        // Switching back to DEFAULT / COMPACT / ICONS preserves persisted custom values.
        WorkspaceStyle toggledBack = reopened.current.style
                .withCardMode(WorkspaceStyle.CARDS_DEFAULT)
                .withCardMode(WorkspaceStyle.CARDS_ICONS)
                .withCardMode(WorkspaceStyle.CARDS_CUSTOM);
        assertEquals(128, toggledBack.customPortraitRailDp);
        assertEquals(236, toggledBack.customLandscapeRailDp);
        assertEquals(84, toggledBack.customPortraitHorizontalRailDp);
        assertEquals(132, toggledBack.customLandscapeHorizontalRailDp);
        // Saved recipe stays isolated.
        assertEquals(WorkspaceStyle.CARDS_COMPACT, reopened.saved.get(0).style.cardMode);
        assertEquals(WorkspaceStyle.DEFAULT_LANDSCAPE_RAIL_DP, reopened.saved.get(0).style.customLandscapeRailDp);

        // Schema 31 migration: legacy slider custom width promotes to CARDS_CUSTOM and restores default baseline.
        JSONObject legacy31 = developmentFixture(31);
        JSONObject currentStyle = legacy31.getJSONObject("current").getJSONObject("style");
        currentStyle.put("portraitRailDp", 142).put("landscapeRailDp", 240).put("maxRailFraction", .35);
        Disk disk = new Disk();
        disk.document = legacy31.toString();
        String original = disk.document;
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(original, disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(WorkspaceStyle.CARDS_CUSTOM, migrated.current.style.cardMode);
        assertEquals(142, migrated.current.style.customPortraitRailDp);
        assertEquals(240, migrated.current.style.customLandscapeRailDp);
        assertEquals(WorkspaceStyle.DEFAULT_PORTRAIT_RAIL_DP, migrated.current.style.portraitRailDp);
        assertEquals(WorkspaceStyle.DEFAULT_LANDSCAPE_RAIL_DP, migrated.current.style.landscapeRailDp);
        assertEquals(WorkspaceStyle.DEFAULT_MAX_RAIL_FRACTION, migrated.current.style.maxRailFraction, .001f);
        assertEquals(WorkspaceStyle.DEFAULT_HORIZONTAL_RAIL_DP, migrated.current.style.customLandscapeHorizontalRailDp);

        // Reject legacy cardMode=3, unexpected custom fields in v31, corrupt legacy maxRailFraction, out-of-range or wrong types in the current format.
        JSONObject badLegacyMode = developmentFixture(31);
        badLegacyMode.getJSONObject("current").getJSONObject("style").put("cardMode", WorkspaceStyle.CARDS_CUSTOM);
        rejectWithoutWriting(badLegacyMode);
        JSONObject badLegacyField = developmentFixture(31);
        badLegacyField.getJSONObject("current").getJSONObject("style").put("customLandscapeRailDp", 200);
        rejectWithoutWriting(badLegacyField);
        JSONObject badLegacyFraction = developmentFixture(31);
        badLegacyFraction.getJSONObject("current").getJSONObject("style")
                .put("portraitRailDp", 142).put("landscapeRailDp", 240).put("maxRailFraction", 0.9);
        rejectWithoutWriting(badLegacyFraction);
        JSONObject badRange = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
        badRange.getJSONObject("current").getJSONObject("style").put("customLandscapeRailDp", 39);
        rejectWithoutWriting(badRange);
        JSONObject badHorizRange = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
        badHorizRange.getJSONObject("current").getJSONObject("style").put("customPortraitHorizontalRailDp", 301);
        rejectWithoutWriting(badHorizRange);
        JSONObject badType = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
        badType.getJSONObject("current").getJSONObject("style").put("customLandscapeRailDp", "200");
        rejectWithoutWriting(badType);
        JSONObject missingField = developmentFixture(WorkspaceCodec.SCHEMA_VERSION);
        missingField.getJSONObject("current").getJSONObject("style").remove("customLandscapeHorizontalRailDp");
        rejectWithoutWriting(missingField);
    }

    @Test public void schema31MigratesMenuSlotsToDefaultAndValidatesSubsequentCustomization() throws Exception {
        WorkspaceLibrary seed = codec.migrateLegacy("[\"a/.Main\",\"b/.Main\"]");
        WorkspaceDefinition saved = seed.current.named("saved-menu-slots", "办公组合");
        WorkspaceLibrary base = seed.withSaved(Collections.singletonList(saved));
        JSONObject v31 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(base)), 31);
        assertEquals(31, v31.getInt("schemaVersion"));
        assertFalse(v31.getJSONObject("menuPreferences").has("menuSlots"));

        Disk disk = new Disk();
        disk.document = v31.toString();
        String original = disk.document;
        WorkspaceRepository repo = new WorkspaceRepository(disk);

        // Write failure during schema 31 migration must leave original file untouched and allow retry.
        disk.fail = true;
        assertThrows(IOException.class, repo::load);
        assertEquals(original, disk.document);

        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertEquals(MenuSlots.DEFAULT, migrated.menuPreferences.slots);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        assertEquals(saved.id, migrated.saved.get(0).id);
        assertEquals(seed.current.cards.get(0).id, migrated.current.cards.get(0).id);

        // Persisting custom hero slots (including EMPTY) and phone side action round-trips cleanly without mutating saved recipes.
        MenuSlots custom = new MenuSlots(
                MenuSlotAction.POWER_OVERLAY,
                MenuSlotAction.EMPTY,
                MenuSlotAction.OPEN_ON_PHYSICAL,
                MenuSlotAction.DOCK_VISIBLE,
                MenuSlotAction.BACK_APP);
        repo.setMenuPreferences(migrated.menuPreferences.withSlots(custom));
        WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
        assertEquals(custom, reopened.menuPreferences.slots);
        assertEquals(saved.id, reopened.saved.get(0).id);
        assertEquals(2, reopened.saved.get(0).cards.size());

        // Corrupt current documents and premature menuSlots on schema 31 must be rejected without writing.
        String validDoc = disk.document;
        JSONObject missingSlots = new JSONObject(validDoc);
        missingSlots.getJSONObject("menuPreferences").remove("menuSlots");
        JSONObject wrongType = new JSONObject(validDoc);
        wrongType.getJSONObject("menuPreferences").put("menuSlots", "OPEN_ON_PHYSICAL");
        JSONObject unknownAction = new JSONObject(validDoc);
        unknownAction.getJSONObject("menuPreferences").getJSONObject("menuSlots").put("stageHeroLeft", "NON_EXISTENT");
        JSONObject duplicateStage = new JSONObject(validDoc);
        duplicateStage.getJSONObject("menuPreferences").getJSONObject("menuSlots")
                .put("stageHeroLeft", "RAIL_ACTIVITY").put("stageHeroRight", "RAIL_ACTIVITY");
        JSONObject invalidModeAction = new JSONObject(validDoc);
        invalidModeAction.getJSONObject("menuPreferences").getJSONObject("menuSlots")
                .put("parallelHeroLeft", "RAIL_ACTIVITY");
        JSONObject invalidPhoneSide = new JSONObject(validDoc);
        invalidPhoneSide.getJSONObject("menuPreferences").getJSONObject("menuSlots")
                .put("phoneSideAction", "PIN_PARALLEL_MENUS");
        JSONObject prematureLegacy = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(validDoc), 31);
        prematureLegacy.getJSONObject("menuPreferences").put("menuSlots",
                new JSONObject(validDoc).getJSONObject("menuPreferences").getJSONObject("menuSlots"));
        JSONObject futureVersion = new JSONObject(validDoc).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);

        for (JSONObject bad : Arrays.asList(missingSlots, wrongType, unknownAction, duplicateStage,
                invalidModeAction, invalidPhoneSide, prematureLegacy, futureVersion)) {
            rejectWithoutWriting(bad);
        }
    }

    private JSONObject railPreview32() throws Exception {
        JSONObject source = developmentFixture(WorkspaceCodec.SCHEMA_VERSION).put("schemaVersion", 32);
        source.getJSONObject("menuPreferences").remove("menuSlots");
        source.getJSONObject("current").getJSONObject("style")
                .put("cardMode", WorkspaceStyle.CARDS_CUSTOM).put("customPortraitRailDp", 143);
        source.getJSONArray("saved").getJSONObject(0).getJSONObject("style")
                .put("cardMode", WorkspaceStyle.CARDS_CUSTOM).put("customLandscapeHorizontalRailDp", 118);
        return source;
    }

    private JSONObject menuPreview32() throws Exception {
        JSONObject source = developmentFixture(31).put("schemaVersion", 32);
        JSONObject slots = developmentFixture(WorkspaceCodec.SCHEMA_VERSION)
                .getJSONObject("menuPreferences").getJSONObject("menuSlots");
        source.getJSONObject("menuPreferences").put("menuSlots",
                slots.put("phoneSideAction", "EMPTY").put("stageHeroLeft", "DOCK_VISIBLE"));
        source.getJSONObject("current").getJSONObject("style")
                .put("portraitRailDp", 143).put("maxRailFraction", .35);
        return source;
    }

    @Test public void bothSchema32PreviewsMigrateOnceAndKeepIndependentSettingsAcrossRestart() throws Exception {
        for (boolean rail : new boolean[]{true, false}) {
            Disk disk = new Disk();
            JSONObject source = rail ? railPreview32() : menuPreview32();
            String original = disk.document = source.toString();
            WorkspaceRepository repo = new WorkspaceRepository(disk);
            disk.fail = true;
            assertThrows(IOException.class, repo::load);
            assertEquals(original, disk.document);
            disk.fail = false;
            WorkspaceLibrary migrated = repo.load();
            assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
            assertEquals(WorkspaceStyle.CARDS_CUSTOM, migrated.current.style.cardMode);
            assertEquals(143, migrated.current.style.customPortraitRailDp);
            MenuSlots expected = rail ? MenuSlots.DEFAULT : MenuSlots.DEFAULT
                    .withPhoneSideAction(MenuSlotAction.EMPTY).withStageHero(0, MenuSlotAction.DOCK_VISIBLE);
            assertEquals(expected, migrated.menuPreferences.slots);
            assertEquals(rail ? 118 : WorkspaceStyle.DEFAULT_HORIZONTAL_RAIL_DP,
                    migrated.saved.get(0).style.customLandscapeHorizontalRailDp);
            assertEquals(1, disk.writes);
            assertEquals(expected, new WorkspaceRepository(disk).load().menuPreferences.slots);
            assertEquals(1, disk.writes);

            MenuSlots edited = expected.withParallelHero(0, MenuSlotAction.POWER_OVERLAY);
            repo.setMenuPreferences(migrated.menuPreferences.withSlots(edited));
            repo.saveCurrent(migrated.current.withStyle(
                    migrated.current.style.withCustomRailDimension(true, false, 127)));
            WorkspaceLibrary reopened = new WorkspaceRepository(disk).load();
            assertEquals(edited, reopened.menuPreferences.slots);
            assertEquals(127, reopened.current.style.customLandscapeHorizontalRailDp);
            assertEquals(143, reopened.current.style.customPortraitRailDp);
            assertEquals("preset", reopened.saved.get(0).id);
            assertEquals(rail ? 118 : WorkspaceStyle.DEFAULT_HORIZONTAL_RAIL_DP,
                    reopened.saved.get(0).style.customLandscapeHorizontalRailDp);
            for (WorkspaceDefinition definition : Arrays.asList(reopened.current, reopened.saved.get(0))) {
                assertEquals("split", definition.cards.get(0).id);
                assertEquals(2, definition.cards.get(0).apps.size());
                assertEquals("missing/missing.Main", definition.cards.get(0).apps.get(0).component);
            }
        }
    }

    @Test public void ambiguousAndIncompleteSchema32DocumentsAreNeverRewritten() throws Exception {
        rejectWithoutWriting(developmentFixture(31).put("schemaVersion", 32));
        rejectWithoutWriting(developmentFixture(WorkspaceCodec.SCHEMA_VERSION).put("schemaVersion", 32));
        JSONObject incomplete = railPreview32();
        incomplete.getJSONArray("saved").getJSONObject(0).getJSONObject("style").remove("customPortraitRailDp");
        rejectWithoutWriting(incomplete);
        JSONObject mixed = menuPreview32();
        mixed.getJSONArray("saved").getJSONObject(0).getJSONObject("style").put("customLandscapeRailDp", 200);
        rejectWithoutWriting(mixed);
        JSONObject malformed = menuPreview32();
        malformed.getJSONObject("menuPreferences").getJSONObject("menuSlots").remove("phoneSideAction");
        rejectWithoutWriting(malformed);
        JSONObject invalidMode = railPreview32();
        invalidMode.getJSONObject("current").getJSONObject("style").put("cardMode", 3.5);
        rejectWithoutWriting(invalidMode);
    }
}
