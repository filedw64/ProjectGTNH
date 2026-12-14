package moze_intel.projecte.integration.gt;

import java.util.Collection;
import java.util.List;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.registry.GameRegistry;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipeConstants;
import gregtech.api.util.GTUtility;
import gregtech.api.util.recipe.Scanning;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * The recipes of the ProjectE super hatches: a crafting table recipe for the dark matter hatch, an assembler recipe for
 * the red matter one, and an assembly line recipe for the pan-galactic one.
 *
 * <p><b>Why {@code GregTechAPI.sAfterGTPostload}.</b> GT flushes its buffered recipe removals in
 * {@code GTModHandler.stopBufferingCraftingRecipes()} ({@code GTModHandler.java:482-492}, from {@code GTMod.java:537}),
 * so an earlier recipe can vanish with a vanilla one somebody targeted; the hook is the list GT drains right after that
 * ({@code GTMod.java:547}) and nulls ({@code GTMod.java:572}), while {@code GTValues.RA} is already up
 * ({@code GTMod.java:225}) and NEI reads a map's backend lazily ({@code GTNEIDefaultHandler.getCache()}). The same
 * ordering is what makes the <b>crafting table</b> recipe safe here: the buffered pass has already run when this hook
 * fires, so {@code GameRegistry.addShapedRecipe} lands in {@code CraftingManager} behind GT's bulk removals and cannot
 * be taken back by them. NEI is not a problem either way - it collects handler metadata at load complete
 * ({@code NEIModContainer.java:113-118}) and reads {@code CraftingManager} when a world is loaded, i.e. after this.
 *
 * <p><b>Why the output id is runtime.</b> {@link GTContent} allocates each meta id below
 * {@code GTHatchConfig.idCeiling()}, so a hardcoded 32700 becomes another MTE after one config edit or GT update and
 * damage -1 is no item; the stack is what {@code MetaTileEntity.getStackForm} builds
 * ({@code MetaTileEntity.java:185-187}). An id of -1 skips the recipe with a warning.
 *
 * <p><b>What the assembly line demands</b> ({@code GTRecipeConstants.java:511-527}). The one adder validates 4..16 item
 * inputs, exactly one item output, no fluid outputs, and <b>1..4 fluid inputs</b> - a recipe with no fluid at all is
 * invalidated by {@code validateInputFluidCount(1, 4)} ({@code GTRecipeBuilder.java:739-743}) and would be dropped
 * without a log line, which is why the pan-galactic recipe carries four molten metals at the upper end of that band.
 * That count is not free either: the machine checks {@code mInputHatches.size() < tRecipe.mFluidInputs.length}
 * ({@code MTEAssemblyLine.java:244}), and its structure admits four input hatches ({@code MTEAssemblyLine.java:103}), so
 * four fluids is the most a recipe can ask for and still be runnable. The adder also needs {@code RESEARCH_ITEM}
 * metadata; {@code null} there returns an empty list ({@code :524-527}), i.e. no recipe and the matching scanner entry
 * never appears either.
 *
 * <p><b>Why repeated inputs are separate stacks and never a stack size.</b> The assembly line lays its item inputs out
 * four per row ({@code AssemblyLineFrontend.java:30-32}), and GT's own recipes pass a repeated part as one entry per
 * slot - four {@code OrePrefixes.circuit UV} entries for one grid row ({@code AssemblyLineRecipes.java:799-803}), not a
 * stack of four. {@code GTRecipeBuilder.itemInputs(ItemStack...)} only unifies the entries
 * ({@code GTRecipeBuilder.java:154-156} through {@code GTOreDictUnificator.setStackArray}); it never merges them, so the
 * shape written here is the shape the machine and NEI see. The pan-galactic recipe therefore writes four hulls and four
 * Klein Star Omega as eight separate stacks of one.
 *
 * <p><b>And "separate" is structural, not cosmetic.</b> In the machine each recipe item entry owns one input bus: the
 * check is {@code mInputBusses.size() < tRecipe.mInputs.length} ({@code MTEAssemblyLine.java:244}), the consumption
 * array pairs bus {@code i} with input {@code i} ({@code GTRecipe.java:1010-1031}), and the tooltip says it out loud -
 * "Items &amp; Fluids are inserted in NEI order, one per slice" ({@code MTEAssemblyLine.java:145}). A recipe written as
 * nine entries would run in a nine-slice line; this one needs a <b>twelve-slice</b> line with twelve input buses, which
 * is what the structure's upper bound of sixteen slices allows ({@code beginVariableStructureBlock(5, 16, ...)}).
 */
public final class GTRecipes {

    private static boolean pe$done;
    private GTRecipes() {}

    /** Arms the pass on GT's after-postload drain, or runs it now when that drain was already consumed. */
    public static void pe$schedule() {
        final List<Runnable> hook = GregTechAPI.sAfterGTPostload;
        if (hook != null) {
            hook.add(GTRecipes::pe$register);
            return;
        }
        PELogger.logWarn("GregTechAPI.sAfterGTPostload is gone already, adding the hatch recipes synchronously");
        pe$register();
    }

    /** Idempotent: a hook pass plus the fallback call cannot add a recipe twice. */
    public static void pe$register() {
        if (pe$done) return;
        pe$done = true;
        pe$darkMatterTable();
        pe$redMatterAssembler();
        pe$uegaAssembler();
        pe$panGalacticAssemblyLine();
    }

    /**
     * The dark matter super hatch, <b>crafting table</b>: eight dark matter blocks around one LV machine hull.
     *
     * <p>{@code GameRegistry} and not {@code GTModHandler.addCraftingRecipe} on purpose: GT's adder runs a collision
     * check that silently refuses a shape somebody else already occupies, while the vanilla registry is the one every
     * other ProjectE recipe uses ({@code ObjHandler}) and the one NEI reads.</p>
     */
    private static void pe$darkMatterTable() {
        final int metaId = GTContent.darkMatterId();
        if (metaId < 0) {
            PELogger.logWarn("No crafting recipe for the ProjectE dark matter super hatch: it is not registered");
            return;
        }
        try {
            GameRegistry.addShapedRecipe(
                new ItemStack(GregTechAPI.sBlockMachines, 1, metaId),
                "DDD",
                "DHD",
                "DDD",
                'D',
                new ItemStack(ObjHandler.matterBlock, 1, 0),
                'H',
                ItemList.Hull_LV.get(1));
            PELogger.logInfo(
                "Added the crafting table recipe of the ProjectE dark matter super hatch (meta id " + metaId + ")");
        } catch (Throwable t) {
            PELogger.logWarn("Could not add the crafting table recipe of the ProjectE dark matter super hatch: " + t);
        }
    }

    /**
     * The red matter ultimate hatch, <b>assembler</b>: IV machine hull, 64 red matter and a Klein Star Omega.
     *
     * <p>The circuit is the recipe's program ({@code GTUtility.getIntegratedCircuit(1)}), the same convention GT's own
     * hatch recipes follow ({@code AssemblerRecipes.java:4129-4138}).</p>
     */
    private static void pe$redMatterAssembler() {
        final int metaId = GTContent.redMatterId();
        if (metaId < 0) {
            PELogger.logWarn("No assembler recipe for the ProjectE red matter ultimate hatch: it is not registered");
            return;
        }
        try {
            final Collection<GTRecipe> added = GTValues.RA.stdBuilder()
                .itemInputs(
                    ItemList.Hull_IV.get(1),
                    new ItemStack(ObjHandler.matter, 64, 1),
                    new ItemStack(ObjHandler.kleinStars, 1, 5),
                    GTUtility.getIntegratedCircuit(1))
                .itemOutputs(new ItemStack(GregTechAPI.sBlockMachines, 1, metaId))
                .duration(30 * 20)
                .eut(TierEU.RECIPE_IV)
                .addTo(RecipeMaps.assemblerRecipes);
            // An empty result is how the map says "refused": nothing is logged by GT, so this is the only trace.
            if (added.isEmpty()) {
                PELogger.logWarn(
                    "GregTech refused the assembler recipe of the ProjectE red matter ultimate hatch; it will not exist");
                return;
            }
            PELogger.logInfo(
                "Added the assembler recipe of the ProjectE red matter ultimate hatch (meta id " + metaId + ")");
        } catch (Throwable t) {
            PELogger.logWarn("Could not add the assembler recipe of the ProjectE red matter ultimate hatch: " + t);
        }
    }

    /**
     * The UEGA, <b>assembler</b>: an AEGU inside a UV machine casing, fed with the matter blocks, the nether stars and
     * the MK3 collectors the array is built from.
     *
     * <p><b>Why {@code itemInputsUnsafe} and not {@code itemInputs}.</b> Every count below is above 64.
     * {@code itemInputs(ItemStack...)} unifies each stack with {@code fixItemArray(inputs, false)}
     * ({@code GTRecipeBuilder.java:265-268}), which reaches {@code GTUtility.copyAmount}, and that method clamps
     * {@code if (aAmount > 64) aAmount = 64} ({@code GTUtility.java:2862-2865}). 256, 1024 and 8192 would each collapse
     * to 64 with no log line at all. {@code itemInputsUnsafe(ItemStack...)} passes {@code true} to the same helper
     * ({@code GTRecipeBuilder.java:277-280}), so the unifier takes its unsafe branch ({@code GTOreDictUnificator.java:189},
     * javadoc at {@code :187}: "If true, it does not limit stack size to 64") and copies through
     * {@code GTUtility.copyAmountUnsafe} ({@code GTOreDictUnificator.java:208}, {@code GTUtility.java:2887}), which keeps
     * the count.</p>
     *
     * <p><b>Why six inputs are safe.</b> {@code assemblerRecipes} declares {@code maxIO(9, 1, 1, 0)}
     * ({@code RecipeMaps.java:922-924}), i.e. nine item inputs, and unlike the assembly line it carries no
     * {@code validateInputCount}, so a wide recipe is not dropped. A minute at UV ({@code 60 * 20} ticks) is the duration
     * the pan-galactic hatch beside it uses.</p>
     */
    private static void pe$uegaAssembler() {
        try {
            final Collection<GTRecipe> added = GTValues.RA.stdBuilder()
                // itemInputsUnsafe: 256/1024/8192 would be clamped to 64 by the plain itemInputs overload.
                .itemInputsUnsafe(
                    new ItemStack(ObjHandler.aegu),
                    ItemList.Casing_UV.get(1),
                    new ItemStack(ObjHandler.matterBlock, 256, 1),
                    new ItemStack(ObjHandler.matterBlock, 1024, 0),
                    new ItemStack(Items.nether_star, 8192),
                    new ItemStack(ObjHandler.collectorMK3, 8192))
                .itemOutputs(new ItemStack(ObjHandler.uega))
                .duration(60 * 20)
                .eut(TierEU.RECIPE_UV)
                .addTo(RecipeMaps.assemblerRecipes);
            // An empty result is how the map says "refused": nothing is logged by GT, so this is the only trace.
            if (added.isEmpty()) {
                PELogger.logWarn("GregTech refused the assembler recipe of the ProjectE UEGA; it will not exist");
                return;
            }
            PELogger.logInfo("Added the assembler recipe of the ProjectE UEGA");
        } catch (Throwable t) {
            PELogger.logWarn("Could not add the assembler recipe of the ProjectE UEGA: " + t);
        }
    }

    /**
     * The pan-galactic hatch, <b>assembly line</b>. The twelve item inputs are the grid NEI draws, four per row:
     *
     * <pre>
     * UV hull      UV hull      UV hull      UV hull
     * red matter   dark matter  aeternalis   philosopher's stone
     * star Omega   star Omega   star Omega   star Omega
     * </pre>
     *
     * <p>Matter metas are ProjectE's own: 0 is dark matter, 1 is red matter, {@code fuels} meta 2 is aeternalis fuel
     * and {@code philosStone} the philosopher's stone ({@code ObjHandler} recipe table, {@code :475-634}).</p>
     *
     * <p>The research item is the red matter hatch - the tier below, so the line has to be built before this one can be
     * researched. When that hatch failed to register the Omega star stands in: a recipe whose research item cannot be
     * built would never unlock.</p>
     */
    private static void pe$panGalacticAssemblyLine() {
        final int metaId = GTContent.panGalacticId();
        if (metaId < 0) {
            PELogger.logWarn("No assembly line recipe for the ProjectE pan-galactic hatch: it is not registered");
            return;
        }
        try {
            final Collection<GTRecipe> added = GTValues.RA.stdBuilder()
                .itemInputs(
                    // Row 1 - four UV hulls, one stack each: four separate entries, never Hull_UV.get(4).
                    ItemList.Hull_UV.get(1),
                    ItemList.Hull_UV.get(1),
                    ItemList.Hull_UV.get(1),
                    ItemList.Hull_UV.get(1),
                    // Row 2 - one of each reagent.
                    new ItemStack(ObjHandler.matter, 1, 1),
                    new ItemStack(ObjHandler.matter, 1, 0),
                    new ItemStack(ObjHandler.fuels, 1, 2),
                    new ItemStack(ObjHandler.philosStone, 1),
                    // Row 3 - four Klein Star Omega, one stack each.
                    new ItemStack(ObjHandler.kleinStars, 1, 5),
                    new ItemStack(ObjHandler.kleinStars, 1, 5),
                    new ItemStack(ObjHandler.kleinStars, 1, 5),
                    new ItemStack(ObjHandler.kleinStars, 1, 5))
                // The assembly line adder insists on 1..4 fluid inputs (validateInputFluidCount(1, 4)); four is the
                // upper end, and it is also the reason the machine needs four input hatches - mInputHatches.size() must
                // reach tRecipe.mFluidInputs.length (MTEAssemblyLine.java:244), and the structure's hatch adder allows
                // exactly four (MTEAssemblyLine.java:103). 1152 L is eight ingots of each.
                .fluidInputs(
                    Materials.Polybenzimidazole.getMolten(1152),
                    Materials.Osmium.getMolten(1152),
                    Materials.Cerium.getMolten(1152),
                    Materials.Europium.getMolten(1152))
                .itemOutputs(new ItemStack(GregTechAPI.sBlockMachines, 1, metaId))
                .metadata(GTRecipeConstants.RESEARCH_ITEM, pe$panGalacticResearchItem())
                .metadata(GTRecipeConstants.SCANNING, new Scanning(2 * 60 * 20, TierEU.RECIPE_ZPM))
                .duration(60 * 20)
                .eut(TierEU.RECIPE_UV)
                .addTo(GTRecipeConstants.AssemblyLine);
            if (added.isEmpty()) {
                // validateInputCount / validateInputFluidCount / a null RESEARCH_ITEM all end here, without a GT log
                // line: the AL adder returns an empty list and the recipe, together with its scanner entry, is gone.
                PELogger.logWarn(
                    "GregTech refused the assembly line recipe of the ProjectE pan-galactic hatch (4..16 item inputs,"
                        + " 1..4 fluid inputs and a research item are mandatory); it will not exist");
                return;
            }
            PELogger.logInfo(
                "Added the assembly line recipe of the ProjectE pan-galactic hatch (meta id " + metaId + ")");
        } catch (Throwable t) {
            PELogger.logWarn("Could not add the assembly line recipe of the ProjectE pan-galactic hatch: " + t);
        }
    }

    /** The tier below as the item to scan; never {@code null}, because a null research item drops the recipe. */
    private static ItemStack pe$panGalacticResearchItem() {
        final int redMatterId = GTContent.redMatterId();
        if (redMatterId >= 0) return new ItemStack(GregTechAPI.sBlockMachines, 1, redMatterId);
        return new ItemStack(ObjHandler.kleinStars, 1, 5);
    }
}
