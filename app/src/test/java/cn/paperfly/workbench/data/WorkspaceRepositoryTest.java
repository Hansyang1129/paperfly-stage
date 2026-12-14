package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.*;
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
        JSONObject invalid=new JSONObject(disk.document);invalid.getJSONObject("current").getJSONObject("style").put("cardMode",3);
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

    @Test public void schemaTwentyFivePersistsUnlimitedCanvasBudgetAndOlderSchemasDefaultItOff() throws Exception {
        WorkspaceLibrary initial = new WorkspaceRepository(new Disk()).load();
        MenuPreferences enabled = initial.menuPreferences
                .withUnlimitedCanvasBudget(true)
                .withKeepScreenOn(true);
        String encoded = codec.encode(initial.withMenuPreferences(enabled));
        JSONObject document = new JSONObject(encoded);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, document.getInt("schemaVersion"));
        assertTrue(document.getJSONObject("menuPreferences").getBoolean("unlimitedCanvasBudget"));
        assertTrue(codec.decode(encoded).menuPreferences.unlimitedCanvasBudget);

        JSONObject v24 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(document, 24);
        assertEquals(24, v24.getInt("schemaVersion"));
        assertFalse(v24.getJSONObject("menuPreferences").has("unlimitedCanvasBudget"));
        WorkspaceLibrary migrated = codec.decode(v24.toString());
        assertFalse(migrated.menuPreferences.unlimitedCanvasBudget);
        assertTrue(migrated.menuPreferences.keepScreenOn);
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
        JSONObject schema15 = new JSONObject(schema16).put("schemaVersion", 15);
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

    @Test public void schema18MigratesKeepScreenOnToDisabledAndPersistsChanges() throws Exception {
        String encoded = codec.encode(codec.migrateLegacy("[]"));
        JSONObject schema18 = cn.paperfly.workbench.LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 18);
        assertFalse(schema18.getJSONObject("menuPreferences").has("keepScreenOn"));
        Disk disk = new Disk();
        disk.document = schema18.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary migrated = repo.load();
        assertFalse(migrated.menuPreferences.keepScreenOn);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));

        repo.setMenuPreferences(migrated.menuPreferences.withKeepScreenOn(true));
        WorkspaceLibrary persisted = new WorkspaceRepository(disk).load();
        assertTrue(persisted.menuPreferences.keepScreenOn);

        JSONObject missingField = new JSONObject(disk.document);
        missingField.getJSONObject("menuPreferences").remove("keepScreenOn");
        disk.document = missingField.toString();
        assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());

        JSONObject wrongType = new JSONObject(encoded);
        wrongType.getJSONObject("menuPreferences").put("keepScreenOn", "yes");
        disk.document = wrongType.toString();
        assertThrows(IOException.class, () -> new WorkspaceRepository(disk).load());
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
}
