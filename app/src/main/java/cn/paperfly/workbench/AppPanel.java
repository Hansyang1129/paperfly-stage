package cn.paperfly.workbench;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Searchable app library and editable selection in an independently focusable dialog. */
final class AppPanel extends Dialog {
    static final int INK = WorkbenchUi.INK, MUTED = WorkbenchUi.MUTED, ACCENT = WorkbenchUi.ACCENT;
    static final int TILE = Color.rgb(52,59,69);

    private static void applyIconClip(ImageView view) {
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View target, Outline outline) {
                int width = target.getWidth();
                int height = target.getHeight();
                if (width <= 0 || height <= 0) return;
                outline.setRoundRect(0, 0, width, height, AppPanelGeometry.iconCornerRadiusPx(width, height));
            }
        });
        view.setClipToOutline(true);
    }

    static final class Item {
        final int id, slot, cardCount, userId;
        final String component, name, key;
        final boolean primary, ready, failed;

        Item(int id, String component, String name, boolean primary, boolean ready, boolean failed,
             int slot, int cardCount) {
            this(id,component,name,primary,ready,failed,slot,cardCount,0);
        }

        Item(int id, String component, String name, boolean primary, boolean ready, boolean failed,
             int slot, int cardCount, int userId) {
            this.id = id;
            this.slot = slot;
            this.cardCount = cardCount;
            this.component = component;
            this.name = name;
            this.userId = userId;
            key = userId + ":" + component;
            this.primary = primary;
            this.ready = ready;
            this.failed = failed;
        }
    }

    interface Host {
        List<Item> selected();
        void add(String component);
        default void add(String component, int userId) { add(component); }
        default boolean supportsClones() { return false; }
        void remove(int id);
        void move(int id, int delta);
        void select(int id);
    }

    private final Activity activity;
    private final Host host;
    private final Runnable confirmSelection;
    private final AppCatalog catalog;
    private final LibraryAdapter libraryAdapter = new LibraryAdapter();
    private final SelectedAdapter selectedAdapter = new SelectedAdapter();
    private final WallpaperBackdrop backdrop = new WallpaperBackdrop();
    private final Drawable iconPlaceholder = new ColorDrawable(WorkbenchUi.FIELD);
    private final Map<String, Item> selectedByKey = new HashMap<>();
    private final Runnable applyPending = this::applyDirectoryUpdates;
    private final ViewTreeObserver.OnPreDrawListener timingDraw = this::reportDraw;
    private final AppCatalog.Observer observer = new AppCatalog.Observer() {
        @Override public void directoryChanged(AppCatalog.Snapshot snapshot) {
            if (snapshot == directory && !orderDirty) return;
            pendingDirectory = snapshot;
            applyWhenIdle();
        }

        @Override public void iconChanged(String component) {
            refreshVisibleIcon(grid, component);
            refreshVisibleIcon(selectedList, component);
        }

        @Override public void installDatesChanged() {
            if (order == AppListOrder.Mode.INSTALLED) {
                orderDirty = true;
                applyWhenIdle();
            }
        }
    };

    private PickerBackdrop hostBackdrop;
    private View boundedDim;
    private RecentEntry legacyRecents;
    private Supplier<List<String>> recentSource;
    private List<String> recent = Collections.emptyList();
    private List<Item> selection = Collections.emptyList();
    private List<AppCatalog.Entry> ordered = Collections.emptyList();
    private final List<AppCatalog.Entry> filtered = new ArrayList<>();
    private AppCatalog.Snapshot directory, pendingDirectory;
    private AppListOrder.Mode order = AppListOrder.Mode.NAME;
    private LinearLayout box, index, searchRow;
    private EditText search;
    private ImageButton clearSearch;
    private GridView grid;
    private ListView selectedList;
    private TextView title, subtitle, empty, hint, status;
    private Button selectedTab, sortButton;
    private PopupWindow sortPopup;
    private boolean managing, compact, pinning, bounded, folder, observed;
    private String replacement;
    private boolean replacementAny;
    private boolean pointerHeld, listMoving, flinging, gridUsed, orderDirty;
    private int lastWidth, lastHeight, columns;
    private long shownAt;
    private boolean reportedWindow, reportedItems, reportedIcons;

    AppPanel(Activity activity, Host host) { this(activity, host, null); }

    AppPanel(Activity activity, Host host, Runnable confirmSelection) {
        super(activity, R.style.AppDrawerTheme);
        this.activity = activity;
        this.host = host;
        this.confirmSelection = confirmSelection;
        catalog = AppCatalog.get(activity);
    }

    AppPanel forPins() {
        pinning = true;
        bounded();
        order = AppListOrder.Mode.NAME;
        return this;
    }

    AppPanel forWorkbench(Supplier<List<String>> recentComponents) {
        return bounded().recentApps(recentComponents);
    }

    AppPanel forFolder() {
        folder = true;
        return bounded();
    }

    AppPanel recentApps(Supplier<List<String>> recentComponents) {
        recentSource = recentComponents;
        return this;
    }

    AppPanel replacing(String card) {
        replacement = card;
        return this;
    }

    AppPanel replacingAny() {
        replacementAny = true;
        return this;
    }

    private AppPanel bounded() {
        getContext().getTheme().applyStyle(R.style.BoundedAppPickerTheme, true);
        bounded = true;
        order = AppListOrder.Mode.RECENT;
        return this;
    }

    private boolean choosing() { return confirmSelection != null; }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(bounded ? 14 : 28), dp(bounded ? 14 : 14), dp(bounded ? 14 : 28), dp(12));
        box.setFocusableInTouchMode(true);

        LinearLayout heading = row();
        LinearLayout words = new LinearLayout(activity);
        words.setOrientation(LinearLayout.VERTICAL);
        title = bounded ? WorkbenchUi.text(activity,"",17,INK) : text("",28,INK);
        title.setTypeface(bounded ? Typeface.create("sans-serif-medium",Typeface.NORMAL)
                : Typeface.DEFAULT_BOLD);
        title.setAccessibilityHeading(true);
        if (bounded) {
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            words.setPaddingRelative(dp(2), 0, 0, 0);
        }
        words.addView(title);
        if (!bounded) {
            subtitle = text("", 12, MUTED);
            words.addView(subtitle);
        }
        heading.addView(words, new LinearLayout.LayoutParams(0,-2,1));
        selectedTab = bounded ? WorkbenchUi.button(activity,"已加入",false) : action("已加入",INK);
        if (bounded) {
            selectedTab.setTextSize(12);
            selectedTab.setSingleLine(true);
            selectedTab.setMinHeight(dp(34));
            selectedTab.setMinimumHeight(dp(34));
            selectedTab.setPaddingRelative(dp(12),0,dp(12),0);
            selectedTab.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.GROUP,WorkbenchUi.LINE,17));
        }
        selectedTab.setOnClickListener(v -> tab(!managing));
        LinearLayout.LayoutParams selectedSpace = bounded
                ? new LinearLayout.LayoutParams(-2, dp(34))
                : new LinearLayout.LayoutParams(dp(90), dp(48));
        if (bounded) selectedSpace.setMarginStart(dp(8));
        heading.addView(selectedTab,selectedSpace);
        View done = headerAction();
        LinearLayout.LayoutParams doneSpace = bounded
                ? new LinearLayout.LayoutParams(choosing() ? -2 : dp(34), dp(34))
                : new LinearLayout.LayoutParams(dp(58), dp(48));
        if (bounded) doneSpace.setMarginStart(dp(8));
        heading.addView(done,doneSpace);
        heading.setMinimumHeight(dp(bounded ? 38 : 72));
        box.addView(heading, new LinearLayout.LayoutParams(-1,-2));
        if (bounded) {
            View divider = new View(activity);
            divider.setBackgroundColor(0x16ffffff);
            LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
            dividerLp.topMargin = dp(10);
            box.addView(divider, dividerLp);
        }

        addSearchControls();

        status = text("",12,MUTED);
        status.setPadding(dp(4),dp(6),dp(4),0);
        status.setVisibility(View.GONE);
        box.addView(status);
        FrameLayout contents = new FrameLayout(activity);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(-1,0,1);
        contentLp.topMargin = dp(bounded ? 8 : 16);
        box.addView(contents,contentLp);
        grid = new GridView(activity);
        grid.setHorizontalSpacing(dp(bounded ? 4 : 12));
        grid.setVerticalSpacing(dp(bounded ? 4 : 8));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(!bounded);
        grid.setVerticalFadingEdgeEnabled(true);
        grid.setFadingEdgeLength(dp(20));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setAdapter(libraryAdapter);
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView list, int state) {
                listMoving = state != SCROLL_STATE_IDLE;
                flinging = state == SCROLL_STATE_FLING;
                if (listMoving) gridUsed = true;
                else {
                    for (int i = 0; i < grid.getChildCount(); i++) ((LibraryTile) grid.getChildAt(i)).bindIcon();
                    applyWhenIdle();
                }
            }
            @Override public void onScroll(AbsListView list, int first, int visible, int count) {}
        });
        contents.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        index = new LinearLayout(activity);
        index.setOrientation(LinearLayout.VERTICAL);
        index.setGravity(Gravity.CENTER);
        contents.addView(index,new FrameLayout.LayoutParams(dp(bounded ? 20 : 25),-1,Gravity.END));
        selectedList = new ListView(activity);
        selectedList.setVerticalScrollBarEnabled(!bounded);
        selectedList.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        selectedList.setDividerHeight(dp(bounded ? 6 : 8));
        selectedList.setAdapter(selectedAdapter);
        contents.addView(selectedList,new FrameLayout.LayoutParams(-1,-1));
        empty = text("正在读取应用…",14,MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        contents.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        hint = text("",bounded ? 12 : 11,MUTED);
        hint.setPadding(dp(bounded ? 4 : 0),dp(bounded ? 8 : 5),0,0);
        box.addView(hint);

        configureWindow();
        AppCatalog.Snapshot initial = catalog.current();
        if (initial != null && !initial.entries.isEmpty()) {
            directory = initial;
            if (order == AppListOrder.Mode.INSTALLED) catalog.loadInstallDates();
            ordered = AppListOrder.sorted(directory.entries, order, recent, catalog.installDates());
        }
        box.getViewTreeObserver().addOnGlobalLayoutListener(this::fitVisibleArea);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (clearSearch != null) clearSearch.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                filter(false);
            }
            public void afterTextChanged(android.text.Editable e) {}
        });
        tab(false);
        if (!ordered.isEmpty()) filter(false);
        box.requestFocus();
    }

    private View headerAction() {
        View done;
        if (bounded && !choosing()) {
            ImageButton close = WorkbenchUi.iconButton(activity,WorkbenchIcon.Kind.CLOSE,"关闭");
            close.setPadding(dp(9), dp(9), dp(9), dp(9));
            close.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.GROUP,WorkbenchUi.LINE,17));
            done = close;
        } else if (bounded) {
            Button confirm = WorkbenchUi.button(activity,"选好了",true);
            confirm.setTextSize(12);
            confirm.setMinHeight(dp(34));
            confirm.setMinimumHeight(dp(34));
            confirm.setPaddingRelative(dp(14),0,dp(14),0);
            confirm.setBackground(WorkbenchUi.touch(activity,ACCENT,17));
            done = confirm;
        } else {
            done = action(choosing() ? "选好了" : "完成", ACCENT);
        }
        done.setOnClickListener(v -> {
            if (choosing() && host.selected().isEmpty()) {
                Toast.makeText(activity, "至少选择一个应用", Toast.LENGTH_SHORT).show();
                return;
            }
            dismiss();
            if (choosing()) confirmSelection.run();
        });
        return done;
    }

    private void addSearchControls() {
        searchRow = row();
        search = new EditText(activity);
        search.setSingleLine();
        search.setTextSize(bounded ? 14 : 15);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setHint(bounded ? "搜索应用、拼音" : "搜索应用 · 支持拼音");
        search.setContentDescription("搜索应用");
        if (bounded) {
            LinearLayout field = row();
            field.setPaddingRelative(dp(12),0,dp(6),0);
            field.setBackground(WorkbenchUi.field(activity,20));
            field.addView(WorkbenchUi.icon(activity,WorkbenchIcon.Kind.SEARCH,MUTED),
                    new LinearLayout.LayoutParams(dp(16),dp(16)));
            search.setPaddingRelative(dp(8),0,dp(4),0);
            search.setBackground(null);
            field.addView(search,new LinearLayout.LayoutParams(0,-1,1));
            clearSearch = new ImageButton(activity);
            clearSearch.setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.CLOSE, MUTED));
            clearSearch.setScaleType(ImageView.ScaleType.FIT_CENTER);
            clearSearch.setPadding(dp(8), dp(8), dp(8), dp(8));
            clearSearch.setBackground(WorkbenchUi.touch(activity, 0, 15));
            clearSearch.setContentDescription("清除搜索");
            clearSearch.setVisibility(View.GONE);
            clearSearch.setOnClickListener(v -> search.setText(""));
            field.addView(clearSearch, new LinearLayout.LayoutParams(dp(30), dp(30)));
            searchRow.addView(field,new LinearLayout.LayoutParams(0,dp(40),1));
            sortButton = WorkbenchUi.button(activity,"",false);
            sortButton.setTextSize(12);
            sortButton.setSingleLine(true);
            sortButton.setMinHeight(dp(40));
            sortButton.setMinimumHeight(dp(40));
            sortButton.setPaddingRelative(dp(12),0,dp(10),0);
            sortButton.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.FIELD,WorkbenchUi.LINE,20));
            Drawable chevron = new WorkbenchIcon(WorkbenchIcon.Kind.CHEVRON_DOWN,MUTED);
            chevron.setBounds(0,0,dp(14),dp(14));
            sortButton.setCompoundDrawablesRelative(null,null,chevron,null);
            sortButton.setCompoundDrawablePadding(dp(4));
        } else {
            search.setPadding(dp(12),0,dp(12),0);
            search.setBackground(round(0x30ffffff,15));
            searchRow.addView(search,new LinearLayout.LayoutParams(0,dp(44),1));
            sortButton = action("", INK);
        }
        sortButton.setOnClickListener(this::showSortChoices);
        LinearLayout.LayoutParams sortSpace = bounded
                ? new LinearLayout.LayoutParams(-2, dp(40))
                : new LinearLayout.LayoutParams(dp(104), dp(48));
        sortSpace.setMarginStart(dp(bounded ? 8 : 6));
        searchRow.addView(sortButton,sortSpace);
        LinearLayout.LayoutParams searchRowLp = new LinearLayout.LayoutParams(-1,-2);
        if (bounded) searchRowLp.topMargin = dp(10);
        box.addView(searchRow, searchRowLp);
        updateSortButton();
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        if (bounded) {
            box.setBackground(WorkbenchUi.glass(activity,24));
            box.setClipToOutline(true);
            setContentView(box);
            setCanceledOnTouchOutside(true);
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setGravity(Gravity.CENTER);
            WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int safeWidth = bounds.width() - safe.left - safe.right;
            int safeHeight = bounds.height() - safe.top - safe.bottom;
            float density = activity.getResources().getDisplayMetrics().density;
            boolean phonePortrait = AppPanelGeometry.isPhonePortrait(safeWidth, safeHeight, density);
            int panelWidth = boundedWidth(safeWidth, safeHeight);
            int panelHeight = AppPanelGeometry.height(safeHeight, safeHeight, dp(16), phonePortrait);
            lastWidth = panelWidth;
            lastHeight = panelHeight;
            grid.setHorizontalSpacing(dp(AppPanelGeometry.isCompactWidth(panelWidth, density) ? 4 : 8));
            columns = AppPanelGeometry.columns(panelWidth - box.getPaddingLeft() - box.getPaddingRight(),
                    density, bounds.width() < bounds.height());
            grid.setNumColumns(columns);
            window.setLayout(panelWidth, panelHeight);
            return;
        }
        InsetBackdropHost backgroundHost = new InsetBackdropHost(activity);
        backgroundHost.avoidIme();
        backgroundHost.scene.addView(box,new FrameLayout.LayoutParams(-1,-1));
        setContentView(backgroundHost);
        window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setNavigationBarDividerColor(Color.TRANSPARENT);
        window.setStatusBarContrastEnforced(false);
        window.setNavigationBarContrastEnforced(false);
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.setFitInsetsTypes(0);
        window.setAttributes(attrs);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        backdrop.apply(window,activity.getWindowManager(),backgroundHost,true);
    }

    @Override public void show() {
        if (isShowing()) return;
        shownAt = BuildConfig.DEBUG ? SystemClock.uptimeMillis() : 0;
        reportedWindow = false;
        reportedItems = false;
        reportedIcons = false;
        if (!bounded) hostBackdrop = new PickerBackdrop(activity);
        boolean deferFocus = false;
        boolean hostBarsHidden = false;
        int hostAppearance = 0;
        if (bounded) {
            Window hostWindow = activity.getWindow();
            WindowInsets hostInsets = hostWindow.getDecorView().getRootWindowInsets();
            hostBarsHidden = hostInsets != null && !hostInsets.isVisible(WindowInsets.Type.systemBars());
            WindowInsetsController hostBars = hostWindow.getInsetsController();
            if (hostBars != null) hostAppearance = hostBars.getSystemBarsAppearance();
            if (hostBarsHidden && getWindow() != null) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                deferFocus = true;
            }
        }
        try {
            if (recentSource != null) recent = new ArrayList<>(recentSource.get());
            super.show();
            WindowInsetsController bars = getWindow().getInsetsController();
            if (!bounded) {
                getWindow().setLayout(-1,-1);
                if (bars != null) bars.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            } else {
                if (bars != null) {
                    if (hostBarsHidden) {
                        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                        bars.hide(WindowInsets.Type.systemBars());
                    } else {
                        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        bars.setSystemBarsAppearance(hostAppearance & mask, mask);
                    }
                }
                if (deferFocus) {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                }
                attachBoundedDim();
            }
            fitVisibleArea();
            observed = true;
            catalog.observe(observer);
            if (order == AppListOrder.Mode.RECENT && recentSource == null) loadLegacyRecents();
            if (BuildConfig.DEBUG) box.getViewTreeObserver().addOnPreDrawListener(timingDraw);
        } catch (RuntimeException error) {
            if (deferFocus && getWindow() != null) {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            }
            dismiss();
            throw error;
        }
    }

    private void fitVisibleArea() {
        if (!isShowing() || search == null) return;
        WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
        Rect bounds = metrics.getBounds();
        int width = bounds.width();
        int height = bounds.height();
        WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
        Insets safe = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int keyboardBottom = Math.max(metrics.getWindowInsets().getInsets(WindowInsets.Type.ime()).bottom,
                insets == null ? 0 : insets.getInsets(WindowInsets.Type.ime()).bottom);
        boolean keyboard = keyboardBottom > safe.bottom || insets != null && insets.isVisible(WindowInsets.Type.ime());
        if (subtitle != null) subtitle.setVisibility(keyboard ? View.GONE : View.VISIBLE);
        if (compact != keyboard) {
            compact = keyboard;
            libraryAdapter.notifyDataSetChanged();
        }
        updateHintVisibility();

        int panelWidth = width;
        int panelHeight = height;
        float density = activity.getResources().getDisplayMetrics().density;
        if (bounded) {
            int safeWidth = width - safe.left - safe.right;
            int safeHeight = height - safe.top - safe.bottom;
            int availableHeight = height - safe.top - Math.max(safe.bottom, keyboardBottom);
            boolean phonePortrait = AppPanelGeometry.isPhonePortrait(safeWidth, safeHeight, density);
            panelWidth = AppPanelGeometry.width(safeWidth, safeHeight, dp(840), density);
            panelHeight = AppPanelGeometry.height(safeHeight, availableHeight, dp(16), phonePortrait);
        }
        if (panelWidth != lastWidth || panelHeight != lastHeight) {
            lastWidth = panelWidth;
            lastHeight = panelHeight;
            if (bounded) {
                grid.setHorizontalSpacing(dp(AppPanelGeometry.isCompactWidth(panelWidth, density) ? 4 : 8));
            }
            int newColumns = bounded
                    ? AppPanelGeometry.columns(panelWidth - box.getPaddingLeft() - box.getPaddingRight(),
                            density, width < height)
                    : Math.max(3,Math.min(10,(width - dp(78)) / dp(100)));
            if (newColumns != columns) {
                columns = newColumns;
                grid.setNumColumns(columns);
            }
            getWindow().setLayout(bounded ? panelWidth : -1, bounded ? panelHeight : -1);
        }
    }

    private int boundedWidth(int width, int height) {
        return AppPanelGeometry.width(width, height, dp(840), activity.getResources().getDisplayMetrics().density);
    }

    @Override public void dismiss() {
        dismissSortPopup();
        if (observed) {
            catalog.removeObserver(observer);
            observed = false;
        }
        if (legacyRecents != null) {
            legacyRecents.close();
            legacyRecents = null;
        }
        if (box != null) {
            box.animate().cancel();
            box.removeCallbacks(applyPending);
            if (BuildConfig.DEBUG) box.getViewTreeObserver().removeOnPreDrawListener(timingDraw);
        }
        if (hostBackdrop != null) {
            hostBackdrop.close();
            hostBackdrop = null;
        }
        detachBoundedDim();
        backdrop.close();
        super.dismiss();
    }

    private void attachBoundedDim() {
        if (boundedDim != null) return;
        ViewGroup hostContent = activity.findViewById(android.R.id.content);
        if (hostContent == null) return;
        View scrim = new View(activity);
        scrim.setBackgroundColor(0x2e080a0e);
        scrim.setTranslationZ(dp(90));
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hostContent.addView(scrim, new ViewGroup.LayoutParams(-1, -1));
        boundedDim = scrim;
    }

    private void detachBoundedDim() {
        if (boundedDim == null) return;
        if (boundedDim.getParent() instanceof ViewGroup) {
            ((ViewGroup) boundedDim.getParent()).removeView(boundedDim);
        }
        boundedDim = null;
    }

    @Override public void onBackPressed() {
        if (dismissSortPopup()) return;
        WindowInsets insets = search == null ? null : search.getRootWindowInsets();
        if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
            InputMethodManager input = activity.getSystemService(InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(search.getWindowToken(),0);
            search.clearFocus();
            box.requestFocus();
            return;
        }
        super.onBackPressed();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pointerHeld = true;
            if (!managing && grid != null) {
                int[] origin = new int[2];
                grid.getLocationOnScreen(origin);
                float x = event.getRawX() - origin[0], y = event.getRawY() - origin[1];
                if (x >= 0 && x < grid.getWidth() && y >= 0 && y < grid.getHeight()) gridUsed = true;
            }
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pointerHeld = false;
            applyWhenIdle();
        }
        return handled;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && grid != null && grid.hasFocus()) gridUsed = true;
        return super.dispatchKeyEvent(event);
    }

    void refreshRecents() {
        if (recentSource == null || order != AppListOrder.Mode.RECENT || gridUsed) return;
        List<String> updated = recentSource.get();
        if (recent.equals(updated)) return;
        recent = new ArrayList<>(updated);
        orderDirty = true;
        applyWhenIdle();
    }

    private void loadLegacyRecents() {
        if (recentSource != null || legacyRecents != null) return;
        legacyRecents = new RecentEntry();
        legacyRecents.load(apps -> {
            if (!isShowing()) return;
            recent = apps;
            if (order != AppListOrder.Mode.RECENT || gridUsed) return;
            orderDirty = true;
            applyWhenIdle();
        }, error -> {});
    }

    private void showSortChoices(View anchor) {
        if (bounded) {
            showBoundedSortChoices(anchor);
            return;
        }
        PopupMenu choices = new PopupMenu(activity,anchor);
        AppListOrder.Mode[] modes = AppListOrder.Mode.values();
        for (int i = 0; i < modes.length; i++) {
            choices.getMenu().add(0,i,i,modes[i].label).setChecked(order == modes[i]);
        }
        choices.getMenu().setGroupCheckable(0,true,true);
        choices.setOnMenuItemClickListener(item -> {
            selectOrder(modes[item.getItemId()]);
            return true;
        });
        choices.show();
    }

    private void showBoundedSortChoices(View anchor) {
        if (sortPopup != null) return;
        LinearLayout rows = WorkbenchUi.column(activity);
        rows.setPadding(dp(4),dp(4),dp(4),dp(4));
        rows.setAccessibilityPaneTitle("应用排序");
        for (AppListOrder.Mode mode : AppListOrder.Mode.values()) {
            boolean selected = mode == order;
            LinearLayout row = WorkbenchUi.menuRow(activity,null,mode.label,false);
            if (selected) {
                row.setBackground(WorkbenchUi.touch(activity,WorkbenchUi.FIELD,10));
                row.setSelected(true);
                row.addView(WorkbenchUi.icon(activity,WorkbenchIcon.Kind.CHECK,ACCENT),
                        new LinearLayout.LayoutParams(dp(18),dp(18)));
            }
            row.setOnClickListener(v -> {
                dismissSortPopup();
                selectOrder(mode);
            });
            rows.addView(row,new LinearLayout.LayoutParams(-1,dp(48)));
        }

        int width = Math.min(dp(184),box.getWidth() - box.getPaddingLeft() - box.getPaddingRight());
        PopupWindow popup = new PopupWindow(rows,width,-2,true);
        popup.setBackgroundDrawable(WorkbenchUi.panel(activity,16));
        popup.setElevation(dp(10));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
        popup.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        popup.setOnDismissListener(() -> sortPopup = null);
        sortPopup = popup;
        popup.showAsDropDown(anchor,0,dp(6),Gravity.END);
    }

    private boolean dismissSortPopup() {
        if (sortPopup == null) return false;
        sortPopup.dismiss();
        return true;
    }

    private void selectOrder(AppListOrder.Mode mode) {
        order = mode;
        gridUsed = false;
        if (recentSource != null) recent = new ArrayList<>(recentSource.get());
        if (order == AppListOrder.Mode.RECENT) loadLegacyRecents();
        orderDirty = true;
        updateSortButton();
        applyDirectoryUpdates();
    }

    private void updateSortButton() {
        sortButton.setText(bounded ? order.label : activity.getString(R.string.app_picker_sort_label, order.label));
        sortButton.setContentDescription("应用排序，" + order.label);
    }

    private void applyWhenIdle() {
        if (box == null || !isShowing() || pointerHeld || listMoving
                || (pendingDirectory == null && !orderDirty)) return;
        box.removeCallbacks(applyPending);
        if (directory == null || directory.entries.isEmpty()) applyDirectoryUpdates();
        else box.postDelayed(applyPending, 140);
    }

    private void applyDirectoryUpdates() {
        if (!isShowing() || pointerHeld || listMoving) return;
        boolean changed = orderDirty || pendingDirectory != null;
        if (pendingDirectory != null) {
            directory = pendingDirectory;
            pendingDirectory = null;
        }
        orderDirty = false;
        if (directory == null || !changed) return;
        if (order == AppListOrder.Mode.INSTALLED) catalog.loadInstallDates();
        ordered = AppListOrder.sorted(directory.entries, order, recent, catalog.installDates());
        filter(gridUsed);
        updateStatus();
    }

    void refresh() {
        if (selectedTab == null) return;
        selection = new ArrayList<>(host.selected());
        selectedByKey.clear();
        for (Item item : selection) selectedByKey.putIfAbsent(item.key,item);
        int count = selection.size();
        String selected = pinning ? "已固定" : choosing() ? "已选择" : "已加入";
        String summary = selected + " " + count + " 个应用";
        if (pinning) summary += " · 点选只固定应用";
        else if (choosing() && !folder) summary += " · 保存后可一键打开";
        if (subtitle != null) {
            if (replacement != null) subtitle.setText(activity.getString(R.string.stage_parallel_picker_target, replacement));
            else if (replacementAny) subtitle.setText(R.string.stage_parallel_picker_choose_target);
            else subtitle.setText(summary);
        } else if (bounded && status != null && (replacement != null || replacementAny)) {
            status.setText(replacement != null
                    ? activity.getString(R.string.stage_parallel_picker_target, replacement)
                    : activity.getString(R.string.stage_parallel_picker_choose_target));
            status.setVisibility(View.VISIBLE);
        }
        selectedTab.setText(managing ? "‹ 全部应用" : selected + " " + count);
        libraryAdapter.notifyDataSetChanged();
        selectedAdapter.notifyDataSetChanged();
        updateEmpty();
    }

    void configurationChanged() {
        dismissSortPopup();
        lastWidth = lastHeight = 0;
        fitVisibleArea();
        catalog.prewarm();
    }

    boolean hasAppDirectory() { return directory != null && directory.state == AppCatalog.State.READY; }

    int visibleAppCount() { return filtered.size(); }

    private void tab(boolean value) {
        managing = value;
        if (bounded && selectedTab != null) {
            selectedTab.setBackground(WorkbenchUi.touchBorder(activity,
                    value ? WorkbenchUi.TILE : WorkbenchUi.GROUP,
                    value ? WorkbenchUi.RIM : WorkbenchUi.LINE, 17));
        }
        if (folder) title.setText(value ? "应用顺序" : "选择应用");
        else if (pinning) title.setText(value ? "固定应用顺序" : "固定应用");
        else if (choosing()) title.setText(value ? "组合顺序" : "选择组合应用");
        else title.setText(value ? "已加入应用" : "添加应用");
        searchRow.setVisibility(value ? View.GONE : View.VISIBLE);
        grid.setVisibility(value ? View.GONE : View.VISIBLE);
        selectedList.setVisibility(value ? View.VISIBLE : View.GONE);
        if (value) {
            search.clearFocus();
            InputMethodManager input = activity.getSystemService(InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(search.getWindowToken(),0);
        }
        String caption;
        if (folder) caption = value ? "↑↓ 调整文件夹应用顺序" : "已固定的应用将在保存后移入此文件夹";
        else if (pinning) caption = value ? "↑↓ 调整固定顺序 · 移除仅取消固定" : "";
        else if (choosing()) caption = value ? "点名称设为默认主应用 · ↑↓ 调整顺序" : "点图标选择或取消，选好后保存组合";
        else caption = value ? "点应用切换主窗 · ↑↓ 排序 · 移除只退出工作台" : "";
        hint.setText(caption);
        updateHintVisibility();
        updateIndex();
        updateStatus();
        refresh();
    }

    private void updateHintVisibility() {
        hint.setVisibility(!compact && hint.length() != 0 ? View.VISIBLE : View.GONE);
    }

    private void filter(boolean preservePosition) {
        int previous = grid.getFirstVisiblePosition();
        String anchor = preservePosition && previous >= 0 && previous < filtered.size()
                ? filtered.get(previous).key : null;
        String query = search.getText().toString();
        filtered.clear();
        int position = 0;
        for (AppCatalog.Entry entry : ordered) {
            if (entry.userId != 0 && !host.supportsClones()) continue;
            if (AppSearchIndex.matches(entry.searchKey, query)) {
                if (entry.key.equals(anchor)) position = filtered.size();
                filtered.add(entry);
            }
        }
        libraryAdapter.notifyDataSetChanged();
        grid.setSelection(position);
        updateIndex();
        updateEmpty();
    }

    private void updateIndex() {
        if (index == null) return;
        index.removeAllViews();
        boolean show = !managing && order == AppListOrder.Mode.NAME && search.length() == 0
                && !filtered.isEmpty();
        index.setVisibility(show ? View.VISIBLE : View.GONE);
        grid.setPaddingRelative(dp(bounded ? 2 : 4),dp(4),dp(show ? (bounded ? 22 : 27) : (bounded ? 2 : 4)),dp(4));
        if (!show) return;
        Map<String,Integer> sections = new LinkedHashMap<>();
        for (int i = 0; i < filtered.size(); i++) sections.putIfAbsent(filtered.get(i).section,i);
        for (Map.Entry<String,Integer> entry : sections.entrySet()) {
            TextView letter = text(entry.getKey(),bounded ? 10 : 11,bounded ? MUTED : INK);
            letter.setGravity(Gravity.CENTER);
            letter.setContentDescription("跳转到 " + entry.getKey());
            index.addView(letter,new LinearLayout.LayoutParams(-1,0,1));
            letter.setOnClickListener(v -> {
                gridUsed = true;
                grid.setSelection(entry.getValue());
            });
        }
    }

    private void updateStatus() {
        String message = "";
        boolean retry = false;
        if (!managing && directory != null) {
            if (directory.state == AppCatalog.State.FAILED && !directory.entries.isEmpty()) {
                message = "应用目录更新失败 · 重试";
                retry = true;
            } else if (order == AppListOrder.Mode.INSTALLED && catalog.readingInstallDates()) {
                message = "正在读取安装时间…";
            }
        }
        status.setText(message);
        status.setOnClickListener(retry ? v -> catalog.retry() : null);
        status.setClickable(retry);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void updateEmpty() {
        boolean none = managing ? selection.isEmpty() : filtered.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        if (!none) return;
        String message;
        boolean retry = false;
        if (managing) message = "还没有应用，去「全部应用」选择";
        else if (directory == null || directory.state == AppCatalog.State.LOADING) message = "正在读取应用…";
        else if (directory.state == AppCatalog.State.FAILED) {
            message = "无法读取应用 · 点此重试";
            retry = true;
        } else if (directory.indexing && search.length() > 0) message = "正在准备拼音搜索…";
        else if (directory.entries.isEmpty()) {
            message = "未读取到应用 · 请检查「读取应用列表」权限后点此重试";
            retry = true;
        } else message = "没有找到匹配的应用";
        empty.setText(message);
        empty.setOnClickListener(retry ? v -> catalog.retry() : null);
        empty.setClickable(retry);
    }

    private void refreshVisibleIcon(AbsListView list, String key) {
        if (list == null || list.getVisibility() != View.VISIBLE) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child instanceof LibraryTile) {
                LibraryTile tile = (LibraryTile) child;
                if (key.equals(tile.key)) tile.bindIcon(true);
            } else if (child instanceof SelectedRow) {
                SelectedRow row = (SelectedRow) child;
                if (row.item != null && key.equals(row.item.key)) row.bindIcon(true);
            }
        }
    }

    private AppCatalog.IconState renderIcon(ImageView image, String key, String component, boolean request) {
        AppCatalog.IconLookup lookup = catalog.lookupIcon(key, component, activity.getResources(), request);
        if (lookup.state == AppCatalog.IconState.READY) {
            image.setImageDrawable(lookup.drawable);
        } else if (lookup.state == AppCatalog.IconState.MISSING) {
            image.setImageResource(android.R.drawable.sym_def_app_icon);
        } else {
            image.setImageDrawable(iconPlaceholder);
        }
        return lookup.state;
    }

    private boolean reportDraw() {
        if (!reportedWindow) {
            reportedWindow = true;
            trace("window_first_frame");
        }
        if (reportedIcons || managing || grid.getChildCount() == 0) return true;
        if (!reportedItems) {
            reportedItems = true;
            trace("first_selectable_frame");
        }
        for (int i = 0; i < grid.getChildCount(); i++) {
            if (!((LibraryTile) grid.getChildAt(i)).hasIcon) return true;
        }
        reportedIcons = true;
        trace("visible_icons_ready");
        box.getViewTreeObserver().removeOnPreDrawListener(timingDraw);
        return true;
    }

    private void trace(String phase) {
        if (BuildConfig.DEBUG && isShowing()) android.util.Log.d("AppPickerTiming",
                phase + " elapsed_ms=" + (SystemClock.uptimeMillis() - shownAt));
    }

    private final class LibraryAdapter extends BaseAdapter {
        @Override public int getCount() { return filtered.size(); }
        @Override public AppCatalog.Entry getItem(int position) { return filtered.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convert, ViewGroup parent) {
            LibraryTile tile = convert instanceof LibraryTile ? (LibraryTile) convert : new LibraryTile();
            tile.bind(getItem(position));
            return tile;
        }
    }

    private final class LibraryTile extends LinearLayout {
        private final ImageView icon;
        private final View badge;
        private final TextView name;
        private final FrameLayout iconBox;
        private String component, key, renderedKey;
        private AppCatalog.IconState renderedState;
        private int renderedVersion = -1;
        private int userId;
        private boolean hasIcon;

        LibraryTile() {
            super(activity);
            setLayoutParams(new AbsListView.LayoutParams(-1, tileHeight()));
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(bounded ? 2 : 4),dp(4),dp(bounded ? 2 : 4),dp(4));
            setFocusable(true);
            if (bounded) setBackground(WorkbenchUi.touch(activity,0,14));
            iconBox = new FrameLayout(activity);
            icon = new ImageView(activity);
            applyIconClip(icon);
            iconBox.addView(icon,new FrameLayout.LayoutParams(iconSize(),iconSize(),Gravity.CENTER));
            if (bounded) {
                ImageView check = WorkbenchUi.icon(activity,WorkbenchIcon.Kind.CHECK,WorkbenchUi.ON_ACCENT);
                check.setPadding(dp(2.5f),dp(2.5f),dp(2.5f),dp(2.5f));
                GradientDrawable ring = WorkbenchUi.shape(activity,ACCENT,9);
                ring.setStroke(dp(1.5f),0xff14171c);
                check.setBackground(ring);
                badge = check;
            } else {
                TextView check = text("✓",12,0xff16332b);
                check.setGravity(Gravity.CENTER);
                check.setBackground(round(ACCENT,12));
                badge = check;
            }
            int badgeSize = dp(bounded ? 16 : 20);
            iconBox.addView(badge,new FrameLayout.LayoutParams(badgeSize,badgeSize,Gravity.BOTTOM | Gravity.END));
            addView(iconBox,new LinearLayout.LayoutParams(iconBoxSize(),iconBoxSize()));
            name = bounded ? WorkbenchUi.text(activity,"",12,INK) : text("",13,INK);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            if (bounded) {
                name.setPadding(dp(2), 0, dp(2), 0);
                LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
                nameLp.topMargin = dp(4);
                addView(name, nameLp);
            } else {
                addView(name,new LinearLayout.LayoutParams(-1,dp(26)));
            }
            setOnClickListener(v -> launchOrChoose());
        }

        void bind(AppCatalog.Entry entry) {
            if (!entry.key.equals(key)) {
                renderedKey = null;
                renderedState = null;
            }
            component = entry.component;
            key = entry.key;
            userId = entry.userId;
            name.setText(entry.name);
            int height = tileHeight();
            // GridView marks its first measurement tile for attachment in these layout params.
            if (getLayoutParams().height != height) {
                getLayoutParams().height = height;
                if (bounded) {
                    icon.getLayoutParams().width = icon.getLayoutParams().height = iconSize();
                    iconBox.getLayoutParams().width = iconBox.getLayoutParams().height = iconBoxSize();
                    iconBox.requestLayout();
                }
                requestLayout();
            }
            Item selected = selectedByKey.get(key);
            badge.setVisibility(selected == null ? View.GONE : View.VISIBLE);
            String state = selected == null ? (pinning ? "固定应用" : choosing() ? "选择应用" : "添加应用")
                    : pinning ? "已固定" : choosing() ? "已选择" : "已加入";
            setContentDescription(entry.name + "，" + state);
            bindIcon();
        }

        private int tileHeight() { return dp(compact ? 70 : bounded ? 84 : 105); }

        private int iconSize() { return dp(bounded ? compact ? 38 : 46 : 48); }

        private int iconBoxSize() { return dp(bounded ? compact ? 44 : 52 : 58); }

        void bindIcon() { bindIcon(false); }

        void bindIcon(boolean force) {
            if (key == null) return;
            int version = catalog.iconVersion();
            if (AppCatalog.shouldSkipIconRebind(force, key.equals(renderedKey), renderedState, renderedVersion, version)) {
                hasIcon = true;
                return;
            }
            AppCatalog.IconState state = renderIcon(icon, key, component, !flinging);
            renderedKey = key;
            renderedState = state;
            renderedVersion = version;
            hasIcon = state != AppCatalog.IconState.LOADING;
        }

        private void launchOrChoose() {
            if (!isShowing()) return;
            Item selected = selectedByKey.get(key);
            if (choosing()) {
                if (selected == null) host.add(component,userId);
                else host.remove(selected.id);
                refresh();
            } else {
                dismiss();
                if (selected == null) host.add(component,userId);
                else host.select(selected.id);
            }
        }
    }

    private final class SelectedAdapter extends BaseAdapter {
        @Override public int getCount() { return selection.size(); }
        @Override public Item getItem(int position) { return selection.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id; }
        @Override public View getView(int position, View convert, ViewGroup parent) {
            SelectedRow row = convert instanceof SelectedRow ? (SelectedRow) convert : new SelectedRow();
            row.bind(getItem(position), position);
            return row;
        }
    }

    private final class SelectedRow extends LinearLayout {
        private final ImageView icon;
        private final TextView label, detail;
        private final Button up, down, remove;
        private Item item;
        private String renderedKey;
        private AppCatalog.IconState renderedState;
        private int renderedVersion = -1;

        SelectedRow() {
            super(activity);
            setGravity(Gravity.CENTER_VERTICAL);
            setPaddingRelative(dp(bounded ? 12 : 8),dp(8),dp(bounded ? 8 : 6),dp(8));
            setBackground(bounded
                    ? WorkbenchUi.touchBorder(activity,WorkbenchUi.GROUP,WorkbenchUi.LINE,14)
                    : round(TILE,14));
            setLayoutParams(new AbsListView.LayoutParams(-1,dp(bounded ? 60 : 66)));
            icon = new ImageView(activity);
            applyIconClip(icon);
            int iconDp = bounded ? 36 : 34;
            addView(icon,new LinearLayout.LayoutParams(dp(iconDp),dp(iconDp)));
            LinearLayout words = new LinearLayout(activity);
            words.setOrientation(VERTICAL);
            words.setPaddingRelative(dp(bounded ? 10 : 8),0,dp(6),0);
            label = text("",14,INK);
            if (bounded) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            detail = text("",11,MUTED);
            detail.setSingleLine();
            detail.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(label);
            LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-1, -2);
            if (bounded) detailLp.topMargin = dp(2);
            words.addView(detail, detailLp);
            addView(words,new LinearLayout.LayoutParams(0,-2,1));
            if (!folder) words.setOnClickListener(v -> {
                host.select(item.id);
                if (choosing()) refresh();
                else dismiss();
            });
            up = action("↑",INK);
            down = action("↓",INK);
            remove = action("移除",bounded ? WorkbenchUi.DANGER : Color.rgb(255,175,161));
            if (bounded) {
                up.setMinHeight(dp(32));
                up.setMinimumHeight(dp(32));
                down.setMinHeight(dp(32));
                down.setMinimumHeight(dp(32));
                remove.setTextSize(12);
                remove.setMinHeight(dp(32));
                remove.setMinimumHeight(dp(32));
                remove.setPaddingRelative(dp(10), 0, dp(10), 0);
                up.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.FIELD,WorkbenchUi.LINE,16));
                down.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.FIELD,WorkbenchUi.LINE,16));
                remove.setBackground(WorkbenchUi.touchBorder(activity,WorkbenchUi.DANGER_SURFACE,0x44ff8c82,16));
            }
            up.setOnClickListener(v -> { host.move(item.id,-1); refresh(); });
            down.setOnClickListener(v -> { host.move(item.id,1); refresh(); });
            remove.setOnClickListener(v -> { host.remove(item.id); refresh(); });
            if (bounded) {
                LinearLayout.LayoutParams moveLp = new LinearLayout.LayoutParams(dp(32), dp(32));
                moveLp.setMarginEnd(dp(6));
                addView(up, moveLp);
                LinearLayout.LayoutParams downLp = new LinearLayout.LayoutParams(dp(32), dp(32));
                downLp.setMarginEnd(dp(6));
                addView(down, downLp);
                addView(remove, new LinearLayout.LayoutParams(-2, dp(32)));
            } else {
                addView(up,new LinearLayout.LayoutParams(dp(36),dp(44)));
                addView(down,new LinearLayout.LayoutParams(dp(36),dp(44)));
                addView(remove,new LinearLayout.LayoutParams(dp(48),dp(44)));
            }
        }

        void bind(Item value, int position) {
            if (item == null || !value.key.equals(item.key)) {
                renderedKey = null;
                renderedState = null;
            }
            item = value;
            label.setText(item.name);
            detail.setText(detailText());
            detail.setTextColor(item.primary && !folder ? ACCENT : MUTED);
            up.setContentDescription("上移" + item.name);
            down.setContentDescription("下移" + item.name);
            remove.setContentDescription("移除" + item.name);
            up.setEnabled(choosing() ? position > 0 : item.slot > 1);
            down.setEnabled(choosing() ? position < selection.size() - 1
                    : item.slot > 0 && item.slot < item.cardCount - 1);
            up.setAlpha(up.isEnabled() ? 1 : .35f);
            down.setAlpha(down.isEnabled() ? 1 : .35f);
            bindIcon();
        }

        private String detailText() {
            if (folder) return item.failed ? "暂不可用 · 位置 " + (item.slot + 1) : "位置 " + (item.slot + 1);
            if (pinning) return "固定应用 " + (item.slot + 1);
            if (choosing()) return item.primary ? "默认主应用" : "侧栏应用 " + item.slot;
            if (item.failed) return "无法打开 · 可移除后重试";
            if (!item.ready) return "正在打开…";
            return item.primary ? "主卡片" : "侧卡片 " + item.slot;
        }

        void bindIcon() { bindIcon(false); }

        void bindIcon(boolean force) {
            if (item == null) return;
            int version = catalog.iconVersion();
            if (AppCatalog.shouldSkipIconRebind(force, item.key.equals(renderedKey), renderedState, renderedVersion, version)) {
                return;
            }
            renderedState = renderIcon(icon, item.key, item.component, true);
            renderedKey = item.key;
            renderedVersion = version;
        }
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private Button action(String value, int color) {
        Button button = new Button(activity);
        button.setText(value);
        button.setTextColor(color);
        button.setTextSize(13);
        button.setAllCaps(false);
        button.setPadding(0,0,0,0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackgroundColor(Color.TRANSPARENT);
        return button;
    }

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        return view;
    }

    private int dp(float value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

}
