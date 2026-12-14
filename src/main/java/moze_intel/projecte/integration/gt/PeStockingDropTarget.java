package moze_intel.projecte.integration.gt;

/** Visible slot mapping shared by stocking edits and manual tank layout. */
final class PeStockingDropTarget {

    private PeStockingDropTarget() {}

    static int absolute(int page, int local, int slots, int pageSize) {
        if (page < 0 || local < 0 || local >= pageSize) return -1;
        final long index = (long) page * pageSize + local;
        return index < slots ? (int) index : -1;
    }

    static int tankOffset(int local, int itemSlots, int cellSize, int columns, int gap) {
        final int itemRows = (itemSlots + columns - 1) / columns;
        return (itemRows + local / columns) * cellSize + gap;
    }
}
