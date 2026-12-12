package moze_intel.projecte.integration.ae2;

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import appeng.api.AEApi;
import appeng.api.definitions.IBlocks;
import appeng.api.definitions.IDefinitions;
import appeng.api.definitions.IItemDefinition;
import appeng.api.definitions.IItems;
import appeng.api.definitions.IMaterials;
import appeng.api.definitions.IParts;
import appeng.api.features.IInterfaceTerminalRegistry;
import cpw.mods.fml.common.registry.GameRegistry;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.init.Items;

public final class AEContent {
    public static final Map<String, AEBlock[]> blocks = new LinkedHashMap<>();
    public static final ItemMatterCell[] cells = new ItemMatterCell[3];
    public static final Item[] terminals = new Item[3];
    public static ItemPortableTerminal portable;
    /** AE2 part form of the terminal (W4: ItemPEPartTerminal). */
    public static Item partTerminal;
    /** AE2 part form of the ME interface (W4: ItemPEPartInterface, damage = tier). */
    public static Item partInterface;
    /** W7 intermediate material: TianShu Core, shared gem-tier ingredient. */
    public static Item coreGem;
    /** W7 intermediate material: superrange alloy, gem-tier high-end ingredient. */
    public static Item alloy;
    /** W49: the NC (not consumed) encoded pattern, produced by the encoder when the player marks a zero-count ghost. */
    public static Item ncPattern;
    private static boolean registered;
    /** W16: recipes() moved out of register() so it can run in postInit, after AE2 makeUnique(). */
    private static boolean recipesRegistered;
    /** W28: latched only after AE2's interface terminal registry accepted our classes (see registerInterfaceClasses). */
    private static boolean interfaceClassesRegistered;
    private static final Set<String> recipeOutputs = new HashSet<>();
    private AEContent() {}

    public static void register() {
        if (registered) return;
        registered = true;
        for (String kind : new String[] {"splitter", "assembler", "drive", "interface", "energy", "access", "controller", "cable"}) {
            AEBlock[] levels = new AEBlock[3];
            blocks.put(kind, levels);
            for (AETier tier : AETier.values()) {
                levels[tier.ordinal()] = new AEBlock(tier, kind);
                GameRegistry.registerBlock(levels[tier.ordinal()], "ae_" + tier.id + "_" + kind);
            }
        }
        AEBlock[] terminalBlocks = new AEBlock[3];
        terminalBlocks[2] = new AEBlock(AETier.GEM, "terminal");
        blocks.put("terminal", terminalBlocks);
        GameRegistry.registerBlock(terminalBlocks[2], "ae_gem_terminal");
        for (AETier tier : AETier.values()) {
            int i = tier.ordinal();
            cells[i] = new ItemMatterCell(tier);
            GameRegistry.registerItem(cells[i], "ae_" + tier.id + "_cell");
            if (i < 2) {
                terminals[i] = new Item().setUnlocalizedName("pe_ae_" + tier.id + "_terminal")
                        .setTextureName("projecte:ae/terminal_" + tier.id).setCreativeTab(ObjHandler.tab);
                GameRegistry.registerItem(terminals[i], "ae_" + tier.id + "_terminal");
            } else terminals[i] = Item.getItemFromBlock(terminalBlocks[2]);
        }
        portable = new ItemPortableTerminal();
        GameRegistry.registerItem(portable, "ae_portable_terminal");
        // Part forms: no tile entity of their own, AE2 stores parts inside the host's cable bus (the host is
        // TileSuperconductor for this mod's cable), so only the items need registering.
        partTerminal = new ItemPEPartTerminal();
        GameRegistry.registerItem(partTerminal, "ae_part_terminal");
        partInterface = new ItemPEPartInterface();
        GameRegistry.registerItem(partInterface, "ae_part_interface");
        // W7 intermediates: one item class, two registered instances (no metadata).
        coreGem = new ItemAEMaterial("pe_ae_core_gem", "projecte:ae/core_gem");
        GameRegistry.registerItem(coreGem, "ae_core_gem");
        alloy = new ItemAEMaterial("pe_ae_alloy", "projecte:ae/alloy");
        GameRegistry.registerItem(alloy, "ae_alloy");
        // W49: the NC pattern item (an AE2 ItemEncodedPattern subclass, see ItemNCEncodedPattern). Registered after
        // every other item and block of this method on purpose: 1.7.10 hands out numeric ids in registration order, so
        // appending is what keeps the ids this mod already gave out (:51, :57, :61, :65, :69, :73, :75, :78, :80)
        // exactly where they were. Nothing after this point registers an item or a block - the calls below are tile
        // entities and registries (FluidBridge.register only adds a TileEntity, FluidBridge.java:41-43).
        ncPattern = new ItemNCEncodedPattern();
        GameRegistry.registerItem(ncPattern, "ae_nc_pattern");
        GameRegistry.registerTileEntity(TileSplitter.class, "ProjectE.AESplitter");
        GameRegistry.registerTileEntity(TileParallelAssembler.class, "ProjectE.AEParallelAssembler");
        GameRegistry.registerTileEntity(TilePagedDrive.class, "ProjectE.AEPagedDrive");
        GameRegistry.registerTileEntity(TilePagedInterface.class, "ProjectE.AEPagedInterface");
        GameRegistry.registerTileEntity(TileGeneratingCell.class, "ProjectE.AEGeneratingCell");
        GameRegistry.registerTileEntity(TileSuperTerminal.class, "ProjectE.AESuperTerminal");
        GameRegistry.registerTileEntity(TileRemoteAccess.class, "ProjectE.AERemoteAccess");
        GameRegistry.registerTileEntity(TileOverlimitController.class, "ProjectE.AEOverlimitController");
        GameRegistry.registerTileEntity(TileSuperconductor.class, "ProjectE.AESuperconductor");
        if (AEIntegration.fluids()) FluidBridge.register();
        AEApi.instance().registries().cell().addCellHandler(new MatterCellHandler());
        AENetwork.init();
        // 临时诊断：确认 AE2 集成真的走到最后一步（注册片段完成；配方已移到 postInit）。验证完成后删除。
        int blockCount = 0;
        for (AEBlock[] levels : blocks.values()) for (AEBlock block : levels) if (block != null) blockCount++;
        int itemCount = 0;
        for (ItemMatterCell cell : cells) if (cell != null) itemCount++;
        for (Item terminal : terminals) if (terminal != null) itemCount++;
        if (portable != null) itemCount++;
        moze_intel.projecte.utils.PELogger.logInfo("AE2 integration registered: " + blockCount + " blocks, "
                + itemCount + " items, 9 tile entities (+1 AE2FC dual interface: " + AEIntegration.fluids() + ")");
    }

    /**
     * W28: registers this mod's interface hosts in AE2's interface terminal registry, which is also the class list the
     * pattern optimization matrix walks (ContainerOptimizePatterns.java:144-150 -> Grid.getMachines, Grid.java:214-220).
     * AE2 keys its machine sets by {@code getMachine().getClass()} (GridNode.java:112-114 feeds Grid.java:45 and
     * :127-132), so subclasses of TileInterface/PartInterface stay invisible until their own Class is added.
     * <p>
     * Public API only: {@code AEApi.instance().registries().interfaceTerminal()} (IRegistryContainer.java:79) exposes
     * {@code register(Class<? extends IInterfaceViewable>)} (IInterfaceTerminalRegistry.java:13). No null check is needed
     * because that container field is {@code final} and constructed inline (RegistryContainer.java:47), so the accessor
     * cannot return null.
     * <p>
     * AE2 seeds the registry with TileInterface/PartInterface/PartP2PInterface in its constructor
     * (InterfaceTerminalRegistry.java:23-28), which runs as part of {@code Api}'s singleton init (Api.java:35 + :48-57
     * -> RegistryContainer.java:47) and is forced by the first {@code AEApi.instance()} (AEApi.java:32-37).
     * {@link #register()} already performs that in preInit, a whole lifecycle step before the postInit caller
     * (PECore.postInit), so the registry is populated by then.
     * <p>
     * Idempotent: the registry de-duplicates in a HashSet and the flag latches after a successful pass, so a failed pass
     * can be retried. Any Throwable from the API call is logged instead of breaking startup.
     */
    public static void registerInterfaceClasses() {
        if (interfaceClassesRegistered) return;
        try {
            IInterfaceTerminalRegistry registry = AEApi.instance().registries().interfaceTerminal();
            registry.register(TilePagedInterface.class);
            registry.register(PEPartPagedInterface.class);
            // Same guard as the FluidBridge call in register(): outside it this reference is never resolved, so the
            // ae2fc class is not loaded at all when ae2fc is absent.
            if (AEIntegration.fluids()) registry.register(FluidBridge.DualInterface.class);
            interfaceClassesRegistered = true;
            moze_intel.projecte.utils.PELogger.logDebug("Registered ProjectE interface classes for the AE2 interface"
                    + " terminal / pattern optimization (ae2fc dual interface included: " + AEIntegration.fluids() + ")");
        } catch (Throwable t) {
            moze_intel.projecte.utils.PELogger.logWarn("Could not register ProjectE interface classes with AE2,"
                    + " they stay invisible to the pattern optimization matrix: " + t);
        }
    }

    private static ItemStack one(IItemDefinition definition) {
        ItemStack stack = definition.maybeStack(1).orNull();
        if (stack == null) throw new IllegalStateException("Missing AE2 definition " + definition);
        return stack;
    }

    /**
     * AE2 linkage recipe table (W7): one layout per kind, a different layout per tier, and the gem tier adds the
     * ProjectE gem armor part that matches the device plus the two shared intermediates (TianShu Core / alloy).
     * Tier 0 pairs the AE2 device catalyst with one AE2 secondary part, tier 1/2 upgrade from the previous tier.
     * <p>
     * Separated from {@link #register()} because AE2 deletes the damage ids GTNH camouflages only in
     * Registration.initialize (FMLInitializationEvent), i.e. after preInit. Running this in postInit means every
     * AEApi lookup below already sees the surviving stacks / the external OreDictionary provider.
     * Idempotent: a second call is a no-op; unique() rejects re-adding an output in any case.
     */
    public static void registerRecipes() {
        if (!registered || recipesRegistered) return;
        IDefinitions defs = AEApi.instance().definitions();
        IBlocks aeBlocks = defs.blocks();
        IItems aeItems = defs.items();
        IMaterials aeMats = defs.materials();
        IParts aeParts = defs.parts();

        ItemStack darkMatter = new ItemStack(ObjHandler.matter, 1, 0);
        ItemStack redMatter = new ItemStack(ObjHandler.matter, 1, 1);

        // ---- 中间材料
        unique(new ItemStack(coreGem), "F.F", "FBF", ".F.",
                'F', one(aeMats.fluixPearl()), 'B', one(aeMats.matterBall()));
        // GTNH camouflages AE2 silicon (MaterialType.Silicon damage 5 is removed by ItemMultiMaterial.makeUnique),
        // so the ingredient is the OreDictionary name every producer/consumer in the pack agrees on.
        unique(new ItemStack(alloy), "S.S", "MGM", "S.S",
                'S', "itemSilicon", 'M', redMatter,
                'G', new ItemStack(coreGem));

        // ---- splitter 拆分单元
        unique(new ItemStack(blocks.get("splitter")[0]), ".M.", "ACA", ".M.",
                'M', darkMatter, 'C', one(aeBlocks.craftingUnit()),
                'A', one(aeMats.annihilationCore()));
        unique(new ItemStack(blocks.get("splitter")[1]), "MMM", "MCM", "MMM",
                'M', redMatter, 'C', new ItemStack(blocks.get("splitter")[0]));
        unique(new ItemStack(blocks.get("splitter")[2]), "RGR", ".C.", "R.R",
                'R', ObjHandler.gemChest, 'G', new ItemStack(coreGem),
                'C', new ItemStack(blocks.get("splitter")[1]));

        // ---- assembler 分子装配
        unique(new ItemStack(blocks.get("assembler")[0]), "MAM", ".C.", "M.M",
                'M', darkMatter, 'A', one(aeMats.blankPattern()),
                'C', one(aeBlocks.molecularAssembler()));
        unique(new ItemStack(blocks.get("assembler")[1]), "M.M", "MCM", "MMM",
                'M', redMatter, 'C', new ItemStack(blocks.get("assembler")[0]));
        unique(new ItemStack(blocks.get("assembler")[2]), "MGM", "HCH", "MMM",
                'M', redMatter, 'G', new ItemStack(coreGem),
                'H', ObjHandler.gemHelmet, 'C', new ItemStack(blocks.get("assembler")[1]));

        // ---- drive 驱动器
        unique(new ItemStack(blocks.get("drive")[0]), "MAM", ".C.", "A.A",
                'M', darkMatter, 'A', one(aeBlocks.craftingStorage1k()),
                'C', one(aeBlocks.drive()));
        unique(new ItemStack(blocks.get("drive")[1]), ".M.", "MCM", ".M.",
                'M', redMatter, 'C', new ItemStack(blocks.get("drive")[0]));
        unique(new ItemStack(blocks.get("drive")[2]), "MLM", "GCG", ".M.",
                'M', redMatter, 'L', ObjHandler.gemLegs,
                'G', new ItemStack(coreGem), 'C', new ItemStack(blocks.get("drive")[1]));

        // ---- interface 接口
        unique(new ItemStack(blocks.get("interface")[0]), "AMA", "MCM", "M.M",
                'M', darkMatter, 'A', one(aeParts.iface()),
                'C', one(aeBlocks.iface()));
        unique(new ItemStack(blocks.get("interface")[1]), ".M.", "MCM", "M.M",
                'M', redMatter, 'C', new ItemStack(blocks.get("interface")[0]));
        unique(new ItemStack(blocks.get("interface")[2]), "R.R", "GCG", ".M.",
                'M', redMatter, 'R', ObjHandler.gemChest,
                'G', new ItemStack(coreGem), 'C', new ItemStack(blocks.get("interface")[1]));

        // ---- energy 能源元件
        unique(new ItemStack(blocks.get("energy")[0]), "MAM", "MCM", "A.A",
                'M', darkMatter, 'A', one(aeMats.formationCore()),
                'C', one(aeBlocks.energyCell()));
        unique(new ItemStack(blocks.get("energy")[1]), "MMM", ".C.", ".M.",
                'M', redMatter, 'C', new ItemStack(blocks.get("energy")[0]));
        unique(new ItemStack(blocks.get("energy")[2]), "LXL", "GCG", "MMM",
                'M', redMatter, 'L', ObjHandler.gemLegs,
                'X', new ItemStack(alloy), 'G', new ItemStack(coreGem),
                'C', new ItemStack(blocks.get("energy")[1]));

        // ---- access 无线接入
        unique(new ItemStack(blocks.get("access")[0]), "MAM", "MCM", ".A.",
                'M', darkMatter, 'A', one(aeMats.wirelessBooster()),
                'C', one(aeBlocks.wireless()));
        unique(new ItemStack(blocks.get("access")[1]), "MMM", "MCM", ".M.",
                'M', redMatter, 'C', new ItemStack(blocks.get("access")[0]));
        unique(new ItemStack(blocks.get("access")[2]), "BMB", "GCG", "M.M",
                'M', redMatter, 'B', ObjHandler.gemFeet,
                'G', new ItemStack(coreGem), 'C', new ItemStack(blocks.get("access")[1]));

        // ---- controller 控制器
        unique(new ItemStack(blocks.get("controller")[0]), "AMA", "MCM", "MMM",
                'M', darkMatter, 'A', one(aeMats.logicProcessor()),
                'C', one(aeBlocks.controller()));
        unique(new ItemStack(blocks.get("controller")[1]), "MM.", "MCM", ".MM",
                'M', redMatter, 'C', new ItemStack(blocks.get("controller")[0]));
        unique(new ItemStack(blocks.get("controller")[2]), "MGM", "GCG", "X.X",
                'M', redMatter, 'G', new ItemStack(coreGem),
                'X', new ItemStack(alloy), 'C', new ItemStack(blocks.get("controller")[1]));

        // ---- cable 超导线缆
        unique(new ItemStack(blocks.get("cable")[0]), "MMM", "ACA", "MMM",
                'M', darkMatter, 'A', one(aeMats.fluixCrystal()),
                'C', aeParts.cableDense().stack(appeng.api.util.AEColor.Transparent, 1));
        unique(new ItemStack(blocks.get("cable")[1]), "M.M", "MCM", "M.M",
                'M', redMatter, 'C', new ItemStack(blocks.get("cable")[0]));
        unique(new ItemStack(blocks.get("cable")[2]), "BXB", "GCG", "B.B",
                'B', ObjHandler.gemFeet, 'X', new ItemStack(alloy),
                'G', new ItemStack(coreGem), 'C', new ItemStack(blocks.get("cable")[1]));

        // ---- cell 磁盘
        unique(new ItemStack(cells[0]), ".M.", "MCM", "A.A",
                'M', darkMatter, 'A', one(aeMats.emptyStorageCell()),
                'C', one(aeItems.cell1k()));
        unique(new ItemStack(cells[1]), "MMM", "ACA", ".M.",
                'M', redMatter, 'A', one(aeMats.cardCapacity()),
                'C', new ItemStack(cells[0]));
        unique(new ItemStack(cells[2]), "MHM", "GCG", "MMM",
                'M', redMatter, 'H', ObjHandler.gemHelmet,
                'G', new ItemStack(coreGem), 'C', new ItemStack(cells[1]));

        // ---- terminal 终端
        unique(new ItemStack(terminals[0]), "MAM", "MCM", "MMM",
                'M', darkMatter, 'A', one(aeItems.memoryCard()),
                'C', one(aeParts.terminal()));
        unique(new ItemStack(terminals[1]), "MMM", "ACA", "M.M",
                'M', redMatter, 'A', one(aeMats.cardSpeed()),
                'C', new ItemStack(terminals[0]));
        unique(new ItemStack(partTerminal), "HGH", "LCL", "MMM",
                'M', redMatter, 'H', ObjHandler.gemHelmet,
                'L', ObjHandler.gemLegs, 'G', new ItemStack(coreGem),
                'C', new ItemStack(terminals[1]));

        // ---- 便携终端
        unique(new ItemStack(portable), ".T.", "SES", ".K.",
                'T', new ItemStack(partTerminal), 'S', Items.ender_pearl,
                'E', Items.ender_eye, 'K', new ItemStack(ObjHandler.kleinStars, 1, 5));
        recipesRegistered = true;
        moze_intel.projecte.utils.PELogger.logInfo("AE2 integration recipes registered (postInit): " + recipeOutputs.size() + " outputs");
    }
    private static void unique(ItemStack output, Object... recipe) {
        String key = Item.itemRegistry.getNameForObject(output.getItem()) + ":" + output.getItemDamage();
        if (!recipeOutputs.add(key)) throw new IllegalStateException("Duplicate ProjectE AE recipe: " + key);
        for (Object existing : net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()) {
            ItemStack result = ((net.minecraft.item.crafting.IRecipe) existing).getRecipeOutput();
            if (result != null && result.getItem() == output.getItem() && result.getItemDamage() == output.getItemDamage())
                throw new IllegalStateException("AE recipe output already registered: " + key);
        }
        GameRegistry.addRecipe(new net.minecraftforge.oredict.ShapedOreRecipe(output, recipe) {
            @Override public ItemStack getCraftingResult(net.minecraft.inventory.InventoryCrafting matrix) {
                ItemStack result = super.getCraftingResult(matrix);
                if (result.getItem() instanceof ItemMatterCell) {
                    for (int i = 0; i < matrix.getSizeInventory(); i++) {
                        ItemStack input = matrix.getStackInSlot(i);
                        if (input != null && input.getItem() instanceof ItemMatterCell && input.hasTagCompound()) {
                            // Move the disk identity to the upgraded cell; never duplicate its stored contents.
                            result.setTagCompound((net.minecraft.nbt.NBTTagCompound) input.getTagCompound().copy());
                            break;
                        }
                    }
                }
                return result;
            }
            @Override public boolean matches(net.minecraft.inventory.InventoryCrafting matrix, net.minecraft.world.World world) {
                if (!super.matches(matrix, world)) return false;
                for (int i = 0; i < matrix.getSizeInventory(); i++) {
                    ItemStack input = matrix.getStackInSlot(i);
                    if (input != null && input.getItem() instanceof ItemMatterCell
                            && !(output.getItem() instanceof ItemMatterCell)
                            && !MatterDiskStorage.emptyForRecipe(input)) return false;
                    if (input != null && output.getItem() instanceof ItemMatterCell
                            && input.getItem() instanceof appeng.items.storage.ItemBasicStorageCell
                            && input.hasTagCompound()
                            && (input.getTagCompound().getLong("ic") != 0 || input.getTagCompound().getShort("it") != 0)) return false;
                }
                return true;
            }
        });
    }
}
