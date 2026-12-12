package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.storage.data.IAEItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/**
 * Server side state of one craft order between "amount confirmed" and "CPU confirmed".
 *
 * <p>This is the information AE2's own confirm screen reads: the ordered output and the byte total come from the
 * {@link ICraftingJob} (ContainerCraftConfirm:169-172 populates the plan and stores {@code getByteTotal()}), the CPU
 * rows come from {@link ICraftingGrid#getCpus()} (ContainerCPUTable:73) and the per row decision is the one
 * ContainerCraftConfirm:284-291 applies. This container is not an AEBaseContainer, so the same numbers travel in a
 * snapshot tag instead of sync packets (TerminalContainer.refresh).</p>
 *
 * <p>The plan itself is not serialised here: the panel pages through it, so the one walk lives in
 * TerminalContainer.planIndex and only the output stack (the icon and the name of the confirm panel) is kept.</p>
 *
 * <p>The job is a one shot object holding its whole tree and a copy of the network storage, so nothing here outlives
 * the order: the container drops the reference as soon as the job is submitted, cancelled or expired
 * (TerminalContainer.discardCraft).</p>
 */
final class CraftConfirm {
    static final int STATE_NONE = 0, STATE_CALCULATING = 1, STATE_CONFIRM = 2;
    /**
     * AE2 lists unnamed CPUs last and then by name (ContainerCPUTable:46-47); the same order is the click index.
     * P2-F reads it from {@link TerminalContainer#statusTag} as well, so a player switching between the two faces of
     * the panel finds the same CPU at the same position - one order, not two that happen to agree today.
     */
    static final Comparator<ICraftingCPU> ORDER = (a, b) -> {
        String left = a.getName() == null ? "" : a.getName();
        String right = b.getName() == null ? "" : b.getName();
        if (left.isEmpty() != right.isEmpty()) return left.isEmpty() ? 1 : -1;
        int result = left.compareToIgnoreCase(right);
        return result != 0 ? result : Integer.compare(b.getCoProcessors(), a.getCoProcessors());
    };

    /** The stack the player ordered, already carrying the typed amount. */
    final IAEItemStack request;
    /** Shift and Ctrl start the order without the CPU panel, exactly like AE2's craft amount screen. */
    final boolean autoStart, follow;
    int state = STATE_CALCULATING;
    /** Server ticks this order has been waiting; the container expires it after TerminalContainer.CRAFT_TIMEOUT. */
    int age;
    ICraftingJob job;
    IGrid grid;
    long bytes;
    /** Click index space of the confirm panel: the list is fixed once the job is ready, only the numbers move. */
    final List<ICraftingCPU> cpus = new ArrayList<>();
    /** The ordered output, the one part of the old plan tag the panel still draws. */
    private NBTTagCompound output;

    CraftConfirm(IAEItemStack request, boolean autoStart, boolean follow) {
        this.request = request;
        this.autoStart = autoStart;
        this.follow = follow;
    }

    /** Fills the confirm state from a finished job: byte total, output stack and the CPUs of this grid. */
    void ready(ICraftingJob job, IGrid grid, ICraftingGrid craftingGrid) {
        this.job = job;
        this.grid = grid;
        this.bytes = job.getByteTotal();
        this.output = outputTag(job, request);
        this.state = STATE_CONFIRM;
        this.age = 0;
        for (ICraftingCPU cpu : craftingGrid.getCpus()) cpus.add(cpu);
        Collections.sort(cpus, ORDER);
    }

    /**
     * The test AE2 applies before a CPU row may be picked (ContainerCraftConfirm:284-291), which the CPU itself
     * repeats when the job arrives (CraftingCPUCluster:1019-1021 refuses a busy CPU or too few available bytes).
     * AE2 also lets a job merge into a busy CPU working on the same item; this panel does not, because a merge needs
     * the cluster's own used storage counter ({@code getUsedStorage()}), which is a defaulted interface method that
     * this terminal has no other reason to call.
     */
    boolean selectable(ICraftingCPU cpu) {
        return cpu != null && bytes > 0 && !cpu.isBusy() && cpu.getAvailableStorage() >= bytes;
    }

    /** What the client needs to draw the confirm panel; the output is built once, the CPU half is live. */
    NBTTagCompound snapshot() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("state", state);
        if (state != STATE_CONFIRM) return tag;
        tag.setLong("bytes", bytes);
        if (output != null) tag.setTag("output", output);
        NBTTagList rows = new NBTTagList();
        for (ICraftingCPU cpu : cpus) {
            NBTTagCompound row = new NBTTagCompound();
            String name = cpu.getName();
            row.setString("name", name == null ? "" : name);
            row.setLong("storage", cpu.getAvailableStorage());
            row.setInteger("co", cpu.getCoProcessors());
            row.setBoolean("busy", cpu.isBusy());
            row.setBoolean("ok", selectable(cpu));
            rows.appendTag(row);
        }
        tag.setTag("cpus", rows);
        return tag;
    }

    /**
     * The ordered output: the icon and the name the confirm panel shows. The job output is that stack; the request the
     * player typed is the same item and is the fallback identity when the job reports none.
     */
    private static NBTTagCompound outputTag(ICraftingJob job, IAEItemStack request) {
        NBTTagCompound tag = new NBTTagCompound();
        IAEItemStack result = job.getOutput() == null ? request : job.getOutput();
        if (result != null) result.writeToNBT(tag);
        return tag;
    }
}
