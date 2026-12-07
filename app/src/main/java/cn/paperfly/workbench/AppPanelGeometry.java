package cn.paperfly.workbench;

final class AppPanelGeometry {
    static final float PHONE_MAX_WIDTH_DP = 600f;
    static final float COMPACT_PANEL_WIDTH_DP = 440f;
    static final float ICON_CORNER_RATIO = 0.225f;

    private AppPanelGeometry() {}

    static float iconCornerRadiusPx(int width, int height) {
        int side = Math.min(width, height);
        return side <= 0 ? 0f : side * ICON_CORNER_RATIO;
    }

    static boolean isPhonePortrait(int safeWidth, int safeHeight, float density) {
        return density > 0f && safeHeight > safeWidth && safeWidth / density < PHONE_MAX_WIDTH_DP;
    }

    static boolean isCompactWidth(int panelWidth, float density) {
        return density > 0f && panelWidth / density < COMPACT_PANEL_WIDTH_DP;
    }

    static int width(int safeWidth, int safeHeight, int maxWidth) {
        float fraction = safeWidth >= safeHeight ? .74f : .90f;
        return Math.max(1, Math.min(maxWidth, Math.round(safeWidth * fraction)));
    }

    static int width(int safeWidth, int safeHeight, int maxWidth, float density) {
        if (isPhonePortrait(safeWidth, safeHeight, density)) {
            return Math.max(1, Math.min(maxWidth, Math.round(safeWidth * .92f)));
        }
        return width(safeWidth, safeHeight, maxWidth);
    }

    static int height(int safeHeight, int availableHeight, int verticalMargin) {
        return Math.max(1, Math.min(Math.round(safeHeight * .75f), availableHeight - verticalMargin));
    }

    static int height(int safeHeight, int availableHeight, int verticalMargin, boolean phonePortrait) {
        float fraction = phonePortrait ? .78f : .75f;
        return Math.max(1, Math.min(Math.round(safeHeight * fraction), availableHeight - verticalMargin));
    }

    static int columns(int contentWidth, float density, boolean portrait) {
        if (density <= 0f) return 4;
        float contentDp = contentWidth / density;
        if (contentDp < COMPACT_PANEL_WIDTH_DP) {
            int cols = Math.round((float) Math.floor(contentDp / 72f));
            return Math.max(3, Math.min(4, cols));
        }
        int pitchDp = portrait ? 88 : 90;
        int maxCols = portrait ? 6 : 8;
        return Math.max(2, Math.min(maxCols, (int) (contentDp / pitchDp)));
    }
}
