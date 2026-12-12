package moze_intel.projecte.integration.gt;

import java.util.function.Supplier;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import appeng.api.AEApi;
import bartworks.common.loaders.ItemRegistry;
import bartworks.common.tileentities.multis.MTEBioVat;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.MaterialsUEVplus;
import gregtech.api.enums.MetaTileEntityIDs;
import gregtech.api.interfaces.IItemContainer;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;
import gtPlusPlus.xmod.gregtech.api.interfaces.IGregtechItemContainer;
import gtnhlanth.common.register.LanthItemList;
import ic2.api.item.IC2Items;
import tectech.thing.CustomItemList;
import thaumcraft.common.config.ConfigBlocks;
import thaumcraft.common.config.ConfigItems;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.item.ModItems;
import vazkii.botania.common.item.block.ItemBlockSpecialFlower;
import vazkii.botania.common.lib.LibBlockNames;

/**
 * Icons of the role rail, <b>without a single new texture</b>: every drawn icon is the stack of an item that already
 * exists in the pack, rendered by the same {@code RenderItem} call the pattern window uses for its cells.
 *
 * <ul>
 * <li>{@link HatchRole#PATTERN_INPUT} is AE2's encoded pattern, which is what the window behind that row edits.</li>
 * <li>Every row with a GregTech hatch behind it borrows the item of the hatch it stands for from GT's own
 * {@link ItemList} ({@code Hatch_Output_Bus_ME}, {@code Hatch_Muffler_*, ...}), so the icon is the block a player would
 * have placed.</li>
 * <li>The TecTech rows do the same out of {@link CustomItemList}, the table TecTech registers its hatches and
 * multiblocks in: {@code hatch_CreativeUncertainty} and {@code hatch_CreativeData} <em>are</em> the debug hatches of
 * rows 9 and 18, and {@code dataIn_Wireless_Hatch} is the wireless data <b>input</b> hatch row 16 subclasses
 * ({@code MTEHatchWirelessComputationInput}).</li>
 * <li>A row with no item of its own borrows the machine it serves, because that is what the player recognises: the eye
 * of harmony ({@code Machine_Multi_EyeOfHarmony}) for {@link HatchRole#BOUNDLESS_HARMONY}, the plasma forge
 * ({@code Machine_Multi_PlasmaForge}) for {@link HatchRole#SPACETIME_STASIS}, the forge of the gods
 * ({@code Machine_Multi_ForgeOfGods}) for {@link HatchRole#INFINITE_PARALLEL} - the one int-parallel machine of the pack
 * - and the astral array ({@code astralArrayFabricator}) for {@link HatchRole#MULTIVERSE_COLLAPSE}, the part that
 * unlocks the eye's parallel processing. {@link HatchRole#COSMIC_ENERGY} is TecTech's wireless energy multi hatch, whose
 * item is {@code eM_energyWirelessMulti4_UV}. {@link HatchRole#PROBABILITY_COLLAPSE} is GT++'s quantum force transformer
 * ({@link GregtechItemList#QuantumForceTransformer}) and {@link HatchRole#HYPERSPACETIME_BOOST} the transcendent metal
 * ingot, i.e. the material the row is named after.</li>
 * <li>The rows that describe one of this mod's own blocks rather than a hatch borrow that block: the pan-galactic hatch
 * for {@link HatchRole#SPECTRAL_DECOMPOSITION} and {@link HatchRole#SECOND_SELF_STACK} and the red matter hatch for
 * {@link HatchRole#ATOM_SPECTRAL} - the blocks that carry those rows. The stack is the one {@code GTRecipes} already
 * builds for its recipe output, {@code new ItemStack(GregTechAPI.sBlockMachines, 1, metaId)}, and the meta id <i>is</i>
 * the index in {@link GregTechAPI#METATILEENTITIES}, so {@link #pe$mte} finds the block by its class instead of
 * needing the id itself.</li>
 * <li>{@link HatchRole#HOT_INGOT_ZERO_COOLING} and {@link HatchRole#HOT_INGOT_HEAT_TRANSFER} borrow the two machines the
 * rows are named after, because neither row has an item of its own and neither is a hatch: the multiblock vacuum freezer
 * ({@code Machine_Multi_VacuumFreezer}), where a hot ingot stops being hot, and GT++'s alloy blast smelter
 * ({@code Industrial_AlloyBlastSmelter}), the machine that melts a metal instead of cooling it - the two halves of the same
 * choice this pair of rows makes.</li>
 * <li><b>The module rows (34..62) borrow the block the module takes over</b>, one per family, so the two or three tiers of
 * a family are told apart by the <em>tooltip</em> and not by the picture: the distillation tower
 * ({@code ItemList.Distillation_Tower}) for the three petrochemical rows, IC2's nuclear reactor for the three reactor
 * rows, BloodMagic's blood altar - and its master ritual stone for
 * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC} - GT's PCB factory ({@code ItemList.PCBFactory}) for
 * {@link HatchRole#PCB_FACTORY}, BartWorks' bacterial vat ({@link MTEBioVat}) for the two bio vat rows, and the two
 * beamline hatches of GTNH's own lanthanide line ({@link LanthItemList}) for the quantum beam pair. See the per-family
 * table on {@link #pe$resolve}.</li>
 * <li>Botania, Thaumcraft, IC2 and BloodMagic rows reach into those mods' own item tables: the mana pool at meta 3 (the
 * <em>fabulous</em> pool) for the three mana rows, the alchemy catalyst for the two alchemy rows, the rune altar for
 * {@link HatchRole#VIOLENT_MOON}, the Gaia Spirit ({@code manaResource} meta 5) for
 * {@link HatchRole#GAIA_NIGHTMARE}, the pure daisy for {@link HatchRole#PURE_DAISY_FIELD} - a functional flower has no
 * item of its own, its identity lives in the {@code "type"} NBT, so that row goes through
 * {@code ItemBlockSpecialFlower.ofType} - and for Thaumcraft the arcane worktable ({@code blockTable} meta 15), the
 * crucible ({@code blockMetalDevice} meta 0), the aura node ({@code blockAiry} meta 0, the meta TC4's own
 * {@code ItemNodeRenderer} draws), the runic matrix ({@code blockStoneDevice} meta 2) and the scribing tools
 * ({@code itemInkwell}) for {@link HatchRole#RESEARCH_TABLE_CELESTIAL}.</li>
 * <li><b>Every row a block carries is answered by an item.</b> The single null left in the table is
 * {@link HatchRole#ESSENTIA_OUTPUT_ME}, the retired row no block's set contains; the two letter panel therefore only
 * appears in a pack that is <em>missing</em> the mod a row draws - a wrong item would be worse than no item, because it
 * would claim "this block is that one", and a missing mod is the one case where there is nothing to claim.</li>
 * </ul>
 *
 * <p><b>Why the table is here and not in the enum.</b> {@link HatchRole} is common code loaded on the server too, while
 * an {@link ItemStack} is a client side rendering object, and GT registers its items long after the enum class is
 * initialised. Resolving lazily and caching the answer keeps a null (item not registered yet, or mod absent) from
 * pinning a wrong icon for the rest of the session: the next lookup after the failed one tries again until it succeeds
 * once.</p>
 */
@SideOnly(Side.CLIENT)
final class PEGTHatchIcons {

    private static final ItemStack[] PE_ICONS = new ItemStack[HatchRole.values().length];
    private static final boolean[] PE_RESOLVED = new boolean[HatchRole.values().length];
    /** Abbreviations are drawn every frame, so they are built once; the table is tiny and never changes. */
    private static final String[] PE_ABBREV = new String[HatchRole.values().length];

    /**
     * Botania's mana pool is one block with four metas ({@code BlockPool#getSubBlocks},
     * {@code tile.botania:pool3.name=Fabulous Mana Pool} / {@code 神话魔力池}): 0 normal, 1 the everlasting guilty pool,
     * 2 diluted, 3 fabulous. The three mana rows take the fabulous one, the pool a late-game module is worth.
     */
    private static final int PE_BOTANIA_POOL_FABULOUS = 3;
    /**
     * Botania's {@code manaResource} is indexed by name ({@code LibItemNames.MANA_RESOURCE_NAMES},
     * {@code ItemManaResource.java:135}), and index 5 is {@code lifeEssence} - the Gaia Spirit, {@code 盖亚之魂}.
     */
    private static final int PE_BOTANIA_GAIA_SPIRIT = 5;
    /**
     * Thaumcraft's {@code blockTable} by meta ({@code tile.blockTable.15.name=奥术工作台}): 0/1 plain tables, 14 the
     * deconstruction table, 15 the arcane worktable the aura core row edits.
     */
    private static final int PE_TC_ARCANE_TABLE = 15;
    /** Thaumcraft's {@code blockMetalDevice} by meta: 0 is the crucible ({@code tile.blockMetalDevice.0.name=坩埚}). */
    private static final int PE_TC_CRUCIBLE = 0;
    /**
     * Thaumcraft's {@code blockAiry} by meta: 0 is the aura node ({@code tile.blockAiry.0.name=灵气节点}), and it is one
     * of the two metas its item renderer draws as a node ({@code ItemNodeRenderer#handleRenderType} accepts 0 and 5).
     */
    private static final int PE_TC_NODE = 0;
    /**
     * Thaumcraft's {@code blockStoneDevice} by meta ({@code tile.blockStoneDevice.2.name=符文矩阵}): 0 is the alchemical
     * furnace, 1 the arcane pedestal, 3..7 the infusion pillars - the runic matrix is the structure's centre the infusion
     * row reads.
     */
    private static final int PE_TC_RUNIC_MATRIX = 2;

    private PEGTHatchIcons() {}

    /** The stack standing for the row, or {@code null} when this build has no item for it (draw the abbreviation then). */
    static ItemStack pe$icon(HatchRole role) {
        final int index = role.ordinal();
        if (!PE_RESOLVED[index]) {
            PE_ICONS[index] = pe$resolve(role);
            // A null answer is only cached once it is the truth of a registered item table, never a "not yet" answer:
            // the enum may be touched before GT's items exist, and a permanently cached null would lose the icon.
            PE_RESOLVED[index] = PE_ICONS[index] != null;
        }
        return PE_ICONS[index];
    }

    /**
     * The icon table, in row order - the first 31 rows are the hatch/borrowed-machine rows this class started with, and
     * rows 32..62 are the module rows, grouped per family so that the family's one picture is visible at a glance:
     *
     * <table>
     * <caption>Module families and the block each one takes its picture from</caption>
     * <tr><th>rows</th><th>family</th><th>icon</th></tr>
     * <tr><td>32, 33</td><td>quantum beam</td><td>GTNH's beamline output / input hatch</td></tr>
     * <tr><td>34..36</td><td>petrochemical</td><td>the distillation tower</td></tr>
     * <tr><td>37..39</td><td>IC2 reactor</td><td>IC2's nuclear reactor</td></tr>
     * <tr><td>40..42</td><td>BloodMagic altar</td><td>the blood altar</td></tr>
     * <tr><td>43</td><td>star crushing</td><td>the master ritual stone</td></tr>
     * <tr><td>44..46</td><td>mana generating</td><td>the fabulous mana pool</td></tr>
     * <tr><td>47, 48</td><td>Botania alchemy</td><td>the alchemy catalyst</td></tr>
     * <tr><td>49</td><td>Gaia</td><td>the Gaia Spirit</td></tr>
     * <tr><td>50</td><td>pure daisy field</td><td>the pure daisy (special-flower item)</td></tr>
     * <tr><td>51</td><td>violent moon</td><td>the rune altar</td></tr>
     * <tr><td>52, 53</td><td>Thaumcraft aura core</td><td>the arcane worktable / the crucible</td></tr>
     * <tr><td>54</td><td>infusion matrix</td><td>the runic matrix</td></tr>
     * <tr><td>55, 56</td><td>Thaumcraft node</td><td>the aura node / the scribing tools</td></tr>
     * <tr><td>57</td><td>PCB factory</td><td>GT's PCB factory</td></tr>
     * <tr><td>58, 59</td><td>bee world</td><td>Forestry's apiary, through {@link PeBeeLink}</td></tr>
     * <tr><td>61, 62</td><td>bio vat</td><td>BartWorks' bacterial vat</td></tr>
     * </table>
     *
     * <p><b>Every mod lookup is a lambda.</b> The four {@code compileOnly} mods of the module rows (Botania, Thaumcraft,
     * IC2 and BloodMagic) are resolved through {@link #pe$mod}, which turns a missing mod - the {@code NoClassDefFoundError}
     * of a class that is not there, or the {@code null} of an item field that is not filled yet - back into "no icon". A
     * pack without Botania therefore loses five pictures and keeps its switches, which is the whole point of a fallback
     * that is derived rather than configured.</p>
     */
    private static ItemStack pe$resolve(HatchRole role) {
        switch (role) {
            case PATTERN_INPUT:
                return AEApi.instance()
                    .definitions()
                    .items()
                    .encodedPattern()
                    .maybeStack(1)
                    .orNull();
            case MANUAL_INPUT_4X4:
                return pe$gt(ItemList.Hatch_Input_Bus_IV);
            case DUAL_INPUT_ME:
                return pe$gt(ItemList.Hatch_Input_Bus_ME);
            case ME_OUTPUT_BUS:
                return pe$gt(ItemList.Hatch_Output_Bus_ME);
            case ME_OUTPUT_HATCH:
                return pe$gt(ItemList.Hatch_Output_ME);
            case MUFFLER:
                return pe$gt(ItemList.Hatch_Muffler_LuV);
            case MAINTENANCE:
                return pe$gt(ItemList.Hatch_Maintenance);
            case UNCERTAINTY_PARSER:
                return pe$tt(CustomItemList.hatch_CreativeUncertainty);
            case CATALYST:
                return pe$gt(ItemList.Hatch_Catalyst_Bulk);
            case BULK_CATALYST:
                return pe$gt(ItemList.Hatch_Catalyst_Bulk);
            case DATA_ORB:
                return pe$gt(ItemList.Tool_DataOrb);
            case DATA_ACCESS:
                return pe$gt(ItemList.Hatch_DataAccess_UV);
            case WATER_INTAKE:
                return pe$gt(ItemList.Cell_Water);
            case AIR_INTAKE:
                return pe$gt(ItemList.Cell_Air);
            case CLOUD_CLIENT:
                return pe$tt(CustomItemList.dataIn_Wireless_Hatch);
            case CLOUD_SERVER:
                // TecTech does register its cloud hatches after all (CustomItemList.dataOut_Wireless_Hatch is
                // MTEHatchWirelessComputationOutput), so this row no longer has to borrow the data stick the hatches are
                // programmed with: the two cloud rows are now the two halves of the pair, and are told apart at a glance.
                return pe$tt(CustomItemList.dataOut_Wireless_Hatch);
            case DEBUG_DATA_HATCH:
                return pe$tt(CustomItemList.hatch_CreativeData);
            case INFINITE_PARALLEL:
                return pe$tt(CustomItemList.Machine_Multi_ForgeOfGods);
            case CONTINUUM_MECHANICS:
                // 这一行改的词条原产地就是高炉（MTEElectricBlastFurnace:119-136 的 "every 900K" / "every 1800K"），
                // 拿它当图标比任何抽象符号都直白；与 SPACETIME_STASIS 借等离子熔炉是同一套做法。
                return pe$gt(ItemList.Machine_Multi_BlastFurnace);
            case PROBABILITY_COLLAPSE:
                return pe$gtpp(GregtechItemList.QuantumForceTransformer);
            case MULTIVERSE_COLLAPSE:
                return pe$tt(CustomItemList.astralArrayFabricator);
            case COSMIC_ENERGY:
                return pe$tt(CustomItemList.eM_energyWirelessMulti4_UV);
            case BOUNDLESS_HARMONY:
                return pe$tt(CustomItemList.Machine_Multi_EyeOfHarmony);
            case CELESTIAL_DIVERGENCE:
                // "Quantum Anomaly": GT++'s Laser_Lens_Special at meta 0, not meta 1 - the one item the pack already treats
                // as its stand-in for a divergence, down to GT's own nanite chain reaching for it with that comment. Its
                // tooltip ("probably should shoot it with lasers") is the closest thing to a divergent branch in the pack.
                return GregtechItemList.Laser_Lens_Special == null ? null : GregtechItemList.Laser_Lens_Special.get(0);
            case SPACETIME_STASIS:
                return pe$gt(ItemList.Machine_Multi_PlasmaForge);
            case HYPERSPACETIME_BOOST:
                return pe$mat(MaterialsUEVplus.TranscendentMetal);
            case SPECTRAL_DECOMPOSITION:
                return pe$mte(MTEHatchPanGalactic.class);
            case ATOM_SPECTRAL:
                return pe$mte(MTEHatchRedMatterUltimate.class);
            case SECOND_SELF_STACK:
                return pe$mte(MTEHatchPanGalactic.class);
            case HOT_INGOT_ZERO_COOLING:
                // The machine the row stands in for, not a hatch: a hot ingot stops being hot in a vacuum freezer, and
                // that is the whole of what this row does to it.
                return pe$gt(ItemList.Machine_Multi_VacuumFreezer);
            case HOT_INGOT_HEAT_TRANSFER:
                // The counterpart of the row above: the alloy blast smelter melts a metal instead of cooling it, which is
                // what "lossless heat transfer" keeps. It is GT++'s multiblock ({@code MTEAlloyBlastSmelter}) and not
                // GregTech's single block alloy smelter, so this pair of icons is two multiblocks rather than a
                // multiblock and a block.
                return pe$gtpp(GregtechItemList.Industrial_AlloyBlastSmelter);

            // ---- rows 32..62: the module rows, one picture per family (see the table on this method) ----

            case QUANTUM_BEAM_EMITTER:
                // gtnhlanth registers the pair in its own table (LanthItemList:96-107), one ItemStack per hatch, and the
                // emitter stands on the output side: an emitter pushes a beam onto a pipe, an observer reads one back.
                return pe$mod(() -> pe$copy(LanthItemList.LUV_BEAMLINE_OUTPUT_HATCH));
            case QUANTUM_BEAM_OBSERVER:
                return pe$mod(() -> pe$copy(LanthItemList.LUV_BEAMLINE_INPUT_HATCH));

            case PETROCHEM_DARK_MATTER:
            case PETROCHEM_RED_MATTER:
            case PETROCHEM_PAN_GALACTIC:
                // 三档石化模块接管的是同一种配方表（蒸馏塔），所以三行共用蒸馏塔主方块；档位靠 tooltip 分。
                // ItemList.Distillation_Tower 就是主方块本体（LoaderMetaTileEntities:369 用 MTEDistillationTower 填的）。
                return pe$gt(ItemList.Distillation_Tower);

            case SELF_CONTROL_REACTOR:
            case MOX_REACTOR_DREAM:
            case PHONON_CIRCULATION:
                // IC2 的核反应堆：IC2Items.getItem 反射 ic2.core.Ic2Items.nuclearReactor（该 API 自己吞掉查找失败），
                // 拿到的是 IC2 自己那张表里的共享栈，所以抄一份再存。
                return pe$mod(() -> pe$copy(IC2Items.getItem("nuclearReactor")));

            case BLOOD_TIDE_DARK_MATTER:
            case ALTAR_OVERCLOCK_RED_MATTER:
            case AMONK_HEART_PAN_GALACTIC:
                // 血之祭坛本体（GameRegistry.registerBlock(blockAltar, "Altar")，默认 ItemBlock，meta 0 是最好认的一档）。
                // 血魔法的 ModBlocks 与本文件里 Botania 的同名，所以这一个写全名。
                return pe$mod(() -> pe$block(WayofTime.alchemicalWizardry.ModBlocks.blockAltar, 0));
            case STAR_CRUSHING_PAN_GALACTIC:
                // 「碎星」是仪式行，仪式立在主仪式石上，所以图标是 ModBlocks.blockMasterStone 而不是祭坛。
                return pe$mod(() -> pe$block(WayofTime.alchemicalWizardry.ModBlocks.blockMasterStone, 0));

            case MANA_VACUUM_DARK:
            case ENDOFLAME_ARRAY_RED:
            case CELESTIAL_MANA_OVERFLOW:
                return pe$mod(() -> pe$block(ModBlocks.pool, PE_BOTANIA_POOL_FABULOUS));

            case SAGE_ALCHEMY_RED:
            case SOLAR_TRANSMUTE_CELESTIAL:
                return pe$mod(() -> pe$block(ModBlocks.alchemyCatalyst, 0));

            case GAIA_NIGHTMARE:
                return pe$mod(() -> pe$item(ModItems.manaResource, PE_BOTANIA_GAIA_SPIRIT));

            case PURE_DAISY_FIELD:
                // 功能花（包括白雏菊）没有自己的物品：特殊花是一个方块，具体是哪种花写在物品的 "type" NBT 里
                // （ItemBlockSpecialFlower:100-111，键 SubTileEntity.TAG_TYPE）。ofType() 就是 Botania 自己建栈的入口。
                return pe$mod(() -> ItemBlockSpecialFlower.ofType(LibBlockNames.SUBTILE_PUREDAISY));

            case VIOLENT_MOON:
                return pe$mod(() -> pe$block(ModBlocks.runeAltar, 0));

            case AURA_CORE_ARCANE:
                return pe$mod(() -> pe$block(ConfigBlocks.blockTable, PE_TC_ARCANE_TABLE));
            case AURA_CORE_CRUCIBLE:
                return pe$mod(() -> pe$block(ConfigBlocks.blockMetalDevice, PE_TC_CRUCIBLE));
            case NODE_ANCHOR_CELESTIAL:
                // blockAiry 的方块图标是 blank，物品图标是 taint_over_2（BlockAiryItem:func_94581_a），两者都不像节点；
                // TC4 自己给这个物品注册了 ItemNodeRenderer，而它只对 meta 0/5 生效——所以这一格必须带 meta 0 才画得出节点。
                return pe$mod(() -> pe$block(ConfigBlocks.blockAiry, PE_TC_NODE));
            case INFUSION_MATRIX_CELESTIAL:
                // 注魔矩阵核心读的是注魔那套结构，结构的中心正是符文矩阵（blockStoneDevice meta 2，注魔桩是 3..7），
                // 所以图标取符文矩阵本体。
                return pe$mod(() -> pe$block(ConfigBlocks.blockStoneDevice, PE_TC_RUNIC_MATRIX));
            case RESEARCH_TABLE_CELESTIAL:
                // 天堂研究台研究笔记要笔与墨，图标就取笔与墨（ConfigItems.itemInkwell，"笔与墨"）。
                return pe$mod(() -> pe$item(ConfigItems.itemInkwell, 0));

            case PCB_FACTORY:
                // ItemList.PCBFactory 就是主方块（LoaderMetaTileEntities:484 用 MTEPCBFactory 填的），不是旁边的机壳。
                return pe$gt(ItemList.PCBFactory);

            case BEE_EDEN_RED:
            case BEE_PARADISE_PAN:
                // 蜂箱：Forestry 只由 PeBeeLink 接触（见该类的类注释），所以图标也从那里问。
                return PeBeeLink.pe$apiaryIcon();

            case BIOSPHERE_RED:
            case HEAVEN_PLAN_PAN:
                // 细菌培养缸本体（BartWorks 的 MTEBioVat）。走 GT 自己的 ID 表而不是按类扫 METATILEENTITIES：
                // TwistSpaceTechnology 的 TST_BiosphereIII 是同一张配方表的另一台宿主，按类扫会先撞上它。
                return pe$machine(MetaTileEntityIDs.BioVat.ID);

            case WIRELESS_SEND_BUS:
                // IV 输出总线（{@code ItemList.Hatch_Output_Bus_IV}）：这一行是物品无线发送，外形取 GT 自己的物品输出总线，与角色 2 借 IV 输入总线是同一条做法。
                return pe$gt(ItemList.Hatch_Output_Bus_IV);
            case MANUAL_FLUID_INPUT:
                // IV 四重输入仓（{@code ItemList.Hatch_Input_Multi_2x2_IV}）：GT 的多罐输入仓正是「N 个独立罐」那一族（{@code MTEHatchMultiInput}，与本行端口同父类），所以借它当图标。
                return pe$gt(ItemList.Hatch_Input_Multi_2x2_IV);
            case WIRELESS_SEND_HATCH:
                // 巨型输出仓（BartWorks 的 {@code MTEGiantOutputHatch}）：它的 ItemStack 挂在 {@code ItemRegistry} 的静态字段上，而 BartWorks 就在 GT 的 jar 里。
                return pe$bwGiantOutput();
            case OIL_FIELD_GUARD:
                // 角色 63 管的是 GT 的地下油田，所以图标就是 GT 自己的油机主方块（ItemList.OilDrill1 是四台油机的第一档，
                // 装载 loader 时由 MTEOilDrill1 填进去）。三档共用这一个图标，档位靠标题与正文分。
                return pe$gt(ItemList.OilDrill1);

            default:
                // ESSENTIA_OUTPUT_ME is the one retired row no block ever carries, so it is the one row that answers null
                // on purpose: no block lists it, the GUI never draws it, and nothing can switch it on.
                return null;
        }
    }

    /** One {@link ItemList} row as a stack; {@code null} when GT did not register that row in this pack. */
    private static ItemStack pe$gt(ItemList entry) {
        return entry == null ? null : entry.get(1);
    }

    /**
     * BartWorks' giant output hatch as a stack. BartWorks ships inside the GT5-Unofficial jar, so the field exists
     * whenever GT does; the {@code Throwable} guard is the same one every other mod lookup in this file takes, and a
     * {@code null} here is never cached ({@link #pe$icon}), so a field filled later in pre-init is still picked up.
     */
    private static ItemStack pe$bwGiantOutput() {
        try {
            return pe$copy(ItemRegistry.giantOutputHatch);
        } catch (Throwable t) {
            return null;
        }
    }

    /** One {@link CustomItemList} row as a stack; {@code null} when TecTech did not register that row in this pack. */
    private static ItemStack pe$tt(IItemContainer entry) {
        return entry == null ? null : entry.get(1);
    }

    /** One {@link GregtechItemList} row as a stack; GT++ keeps its own container interface. */
    private static ItemStack pe$gtpp(IGregtechItemContainer entry) {
        return entry == null ? null : entry.get(1);
    }

    /** The ingots of one material; {@code null} while GT's unification table has no ingot for it yet. */
    private static ItemStack pe$mat(Materials material) {
        return material == null ? null : material.getIngots(1);
    }

    /** One block and one meta as a stack; {@code null} for a block that is not there (a mod whose init has not run). */
    private static ItemStack pe$block(Block block, int meta) {
        return block == null ? null : new ItemStack(block, 1, meta);
    }

    /** One item and one meta as a stack; {@code null} for an item that is not there. */
    private static ItemStack pe$item(Item item, int meta) {
        return item == null ? null : new ItemStack(item, 1, meta);
    }

    /** A registered table entry is shared by every caller, so the icon table keeps a copy of its own. */
    private static ItemStack pe$copy(ItemStack stack) {
        return stack == null ? null : stack.copy();
    }

    /** The item form of a machine block by its meta id - the id <i>is</i> the index into GT's MTE table. */
    private static ItemStack pe$machine(int metaId) {
        final Block machines = GregTechAPI.sBlockMachines;
        return machines == null ? null : new ItemStack(machines, 1, metaId);
    }

    /**
     * The item form of an MTE registered in GregTech's table, found by its class: {@code GregTechAPI.sBlockMachines} with
     * the MTE's index as the meta, which is exactly the call {@code GTRecipes} makes for its recipe outputs and the call
     * GregTech itself makes in {@code MetaTileEntity#getStackForm}. Scanning the table for the class therefore needs no
     * id accessor, which matters because the ids {@code GTContent} allocates are private and only exist after
     * registration.
     */
    private static ItemStack pe$mte(Class<?> mteType) {
        final Block machines = GregTechAPI.sBlockMachines;
        if (machines == null) return null;
        final IMetaTileEntity[] registered = GregTechAPI.METATILEENTITIES;
        for (int id = registered.length - 1; id >= 0; id--) {
            if (mteType.isInstance(registered[id])) return new ItemStack(machines, 1, id);
        }
        return null;
    }

    /**
     * One optional mod's lookup, answering {@code null} when that mod is not in this pack.
     *
     * <p>The module rows name Botania, Thaumcraft, IC2 and BloodMagic, all of which are {@code compileOnly}: the dev jar
     * compiles against them, a player's pack may not have them. Each reference sits <i>inside</i> the lambda, so it
     * resolves when the row is first drawn and never when this class initialises - and on a pack without the mod that
     * resolution throws {@link NoClassDefFoundError}, which this hands back as "no icon" instead of as a dead role rail.
     * The helpers inside the lambda answer {@code null} for an item field that exists but is still empty, so a mod in the
     * middle of its own init is covered by the same answer.</p>
     */
    private static ItemStack pe$mod(Supplier<ItemStack> lookup) {
        try {
            return lookup.get();
        } catch (Throwable absent) {
            return null;
        }
    }

    /**
     * Two letters for the fallback panel: the initials of the row's own name ({@code ESSENTIA_OUTPUT_ME} gives
     * {@code EO}, {@code MUFFLER} gives {@code MU}), Derived, so a row added later never needs an entry here. Since the
     * module rows got their borrowed pictures this is what a row shows in a pack that is <em>missing</em> the mod it
     * draws - which is also why the letters stay: they are the only thing that can be drawn for a mod that is not there.
     */
    static String pe$abbrev(HatchRole role) {
        final int index = role.ordinal();
        if (PE_ABBREV[index] == null) PE_ABBREV[index] = pe$buildAbbrev(role);
        return PE_ABBREV[index];
    }

    private static String pe$buildAbbrev(HatchRole role) {
        final StringBuilder letters = new StringBuilder(2);
        for (String part : role.name()
            .split("_")) {
            if (part.isEmpty() || !Character.isLetter(part.charAt(0))) continue;
            letters.append(Character.toUpperCase(part.charAt(0)));
            if (letters.length() == 2) break;
        }
        return letters.toString();
    }

    /** Background of the fallback panel, by hatch family: output green, input blue, muffler grey, private tables slate. */
    static int pe$abbrevColor(HatchRole role) {
        switch (role.target()) {
            case OUTPUT_BUS:
            case OUTPUT_HATCH:
                return 0xFF2E5B45;
            case INPUT_BUS:
            case INPUT_HATCH:
                return 0xFF2C4C6B;
            case MUFFLER:
                return 0xFF4A4A4A;
            case MAINTENANCE:
                return 0xFF6B5B2C;
            case THAUMIC_ESSENTIA:
                return 0xFF53306B;
            default:
                return 0xFF3A3A4E;
        }
    }
}
