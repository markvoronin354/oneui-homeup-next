package dev.stormovar.homeupnext.cylinder.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One home screen page and its icons, as handed to the scripts. Icons are in reading order (left
 * to right, then top to bottom), like Cylinder Reborn's {@code page[i]}.
 */
public final class PageContext {

    public final Entry page;
    final List<Entry> icons = new ArrayList<>();
    final float density;
    int columns, rows;

    /** Script handles, made once per entry (see Cylinder.handle). */
    final java.util.IdentityHashMap<Entry, Object[]> handles = new java.util.IdentityHashMap<>();

    /**
     * @param columns grid columns, or 0 to work them out from the icon positions
     */
    public PageContext(Node page, List<? extends Node> icons, float density, int columns, int rows) {
        this.density = density;
        this.page = new Entry(page, this, density);
        List<Entry> list = new ArrayList<>();
        for (Node n : icons) list.add(new Entry(n, this, density));
        Collections.sort(list, (a, b) -> {
            double ay = a.natTop() + a.natHeight() / 2, by = b.natTop() + b.natHeight() / 2;
            double tol = Math.min(a.natHeight(), b.natHeight()) / 2;
            if (Math.abs(ay - by) > tol) return Double.compare(ay, by);
            return Double.compare(a.natLeft(), b.natLeft());
        });
        this.icons.addAll(list);
        this.columns = columns;
        this.rows = rows;
        if (columns <= 0 || rows <= 0) measureGrid();
        assignCells();
    }

    public int columnsForLog() {
        return columns;
    }

    public int rowsForLog() {
        return rows;
    }

    public int iconCount() {
        return icons.size();
    }

    /**
     * Grid from the icon positions (One UI's own grid size is not reachable by name): the cell
     * pitch is the smallest gap between icon centres, the grid is centred in the page.
     */
    private void measureGrid() {
        double pw = page.natWidth(), ph = page.natHeight();
        double[] px = pitch(true), py = pitch(false);
        if (columns <= 0) columns = clamp((int) Math.round(pw / px[0]), (int) px[1]);
        if (rows <= 0) rows = clamp((int) Math.round(ph / py[0]), (int) py[1]);
    }

    private static int clamp(int n, int atLeast) {
        return Math.max(Math.max(1, atLeast), Math.min(12, n));
    }

    /** {pitch, number of distinct positions} along x or y, from 1x1 icons. */
    private double[] pitch(boolean x) {
        double minSize = Double.MAX_VALUE;
        for (Entry e : icons) minSize = Math.min(minSize, x ? e.natWidth() : e.natHeight());
        if (minSize == Double.MAX_VALUE || minSize <= 1) return new double[]{x ? page.natWidth() / 4 : page.natHeight() / 5, 1};
        List<Double> centers = new ArrayList<>();
        for (Entry e : icons) {
            double size = x ? e.natWidth() : e.natHeight();
            if (size > minSize * 1.5) continue;              // widgets span several cells
            centers.add(x ? e.natLeft() + size / 2 : e.natTop() + size / 2);
        }
        Collections.sort(centers);
        List<Double> distinct = new ArrayList<>();
        for (double c : centers) if (distinct.isEmpty() || c - distinct.get(distinct.size() - 1) > minSize * 0.5) distinct.add(c);
        double pitch = Double.MAX_VALUE;
        for (int i = 1; i < distinct.size(); i++) pitch = Math.min(pitch, distinct.get(i) - distinct.get(i - 1));
        if (pitch == Double.MAX_VALUE) pitch = minSize;
        return new double[]{pitch, distinct.size()};
    }

    private void assignCells() {
        double pw = page.natWidth(), ph = page.natHeight();
        double[] px = pitch(true), py = pitch(false);
        double left = (pw - columns * px[0]) / 2, top = (ph - rows * py[0]) / 2;
        // Anchor the grid on the icons when they don't sit centred (e.g. a top-aligned grid).
        double minL = Double.MAX_VALUE, minT = Double.MAX_VALUE;
        for (Entry e : icons) {
            minL = Math.min(minL, e.natLeft());
            minT = Math.min(minT, e.natTop());
        }
        if (minL != Double.MAX_VALUE && minL < left) left = minL;
        if (minT != Double.MAX_VALUE && minT < top) top = minT;
        for (Entry e : icons) {
            e.column = (int) Math.max(0, Math.min(columns - 1, Math.floor((e.natLeft() - left + 1) / px[0])));
            e.row = (int) Math.max(0, Math.min(rows - 1, Math.floor((e.natTop() - top + 1) / py[0])));
        }
    }

    public void begin() {
        page.begin();
        for (Entry e : icons) e.begin();
    }

    public void finish() {
        page.finish();
        for (Entry e : icons) e.finish();
    }

    public void restore() {
        page.restore();
        for (Entry e : icons) e.restore();
    }

    /** Points the page is shifted by on top of its own position (removes gaps between pages). */
    public void setShiftPx(float px) {
        page.shiftX = px / density;
    }
}
