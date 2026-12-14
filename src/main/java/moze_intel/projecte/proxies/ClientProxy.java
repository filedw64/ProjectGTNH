package moze_intel.projecte.proxies;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import moze_intel.projecte.rendering.MercurialHUD;
import net.minecraft.client.renderer.entity.RenderSnowball;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.MinecraftForge;
import moze_intel.projecte.events.CamouflageRenderHandler;
import moze_intel.projecte.events.EngineerDescentHandler;
import moze_intel.projecte.events.GemCruiseEffects;
import moze_intel.projecte.events.GemFeetFovHandler;
import moze_intel.projecte.events.GuiSlotPickEvents;
import moze_intel.projecte.events.KeyPressEvent;
import moze_intel.projecte.events.PickBlockEvents;
import moze_intel.projecte.events.RenderEvents;
import moze_intel.projecte.events.ToolTipEvent;
import moze_intel.projecte.events.TransmutationRenderingEvent;
import moze_intel.projecte.integration.ae2.AEClientSetup;
import moze_intel.projecte.integration.gt.PeIndustrialCircleRenderer;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.entity.EntityFireProjectile;
import moze_intel.projecte.gameObjs.entity.EntityLavaProjectile;
import moze_intel.projecte.gameObjs.entity.EntityLensProjectile;
import moze_intel.projecte.gameObjs.entity.EntityLootBall;
import moze_intel.projecte.gameObjs.entity.EntityMobRandomizer;
import moze_intel.projecte.gameObjs.entity.EntityNovaCataclysmPrimed;
import moze_intel.projecte.gameObjs.entity.EntityNovaCatalystPrimed;
import moze_intel.projecte.gameObjs.entity.EntitySWRGProjectile;
import moze_intel.projecte.gameObjs.entity.EntityWaterProjectile;
import moze_intel.projecte.gameObjs.tiles.AlchChestTile;
import moze_intel.projecte.gameObjs.tiles.CondenserMK2Tile;
import moze_intel.projecte.gameObjs.tiles.CondenserTile;
import moze_intel.projecte.gameObjs.tiles.DMPedestalTile;
import moze_intel.projecte.manual.ManualPageHandler;
import moze_intel.projecte.playerData.AlchBagProps;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.playerData.TransmutationProps;
import moze_intel.projecte.rendering.ChestItemRenderer;
import moze_intel.projecte.rendering.ChestRenderer;
import moze_intel.projecte.rendering.CondenserItemRenderer;
import moze_intel.projecte.rendering.CondenserMK2ItemRenderer;
import moze_intel.projecte.rendering.CondenserMK2Renderer;
import moze_intel.projecte.rendering.CondenserRenderer;
import moze_intel.projecte.rendering.NovaCataclysmRenderer;
import moze_intel.projecte.rendering.NovaCatalystRenderer;
import moze_intel.projecte.rendering.PedestalItemRenderer;
import moze_intel.projecte.rendering.PedestalRenderer;
import moze_intel.projecte.rendering.WandHudOverlay;
import moze_intel.projecte.rendering.WandRenderer;
import net.minecraft.client.renderer.entity.RenderArrow;
import moze_intel.projecte.gameObjs.entity.EntityPEArrow;
import moze_intel.projecte.rendering.MercurialEyeRenderer;
import moze_intel.projecte.rendering.StarSectionPreviewRenderer;
import moze_intel.projecte.utils.ClientKeyHelper;

public class ClientProxy implements IProxy
{
	// These three following methods are here to prevent a strange crash in the dedicated server whenever packets are received
	// and the wrapped methods are called directly.

	@Override
	public void clearClientKnowledge()
	{
		Transmutation.clearKnowledge(FMLClientHandler.instance().getClientPlayerEntity());
	}

	@Override
	public TransmutationProps getClientTransmutationProps()
	{
		return TransmutationProps.getDataFor(FMLClientHandler.instance().getClientPlayerEntity());
	}

	@Override
	public AlchBagProps getClientBagProps()
	{
		return AlchBagProps.getDataFor(FMLClientHandler.instance().getClientPlayerEntity());
	}

	@Override
	public void registerKeyBinds()
	{
		ClientKeyHelper.registerMCBindings();
	}

	@Override
	public void registerRenderers()
	{
		//Items
		MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(ObjHandler.alchChest), new ChestItemRenderer());
		MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(ObjHandler.condenser), new CondenserItemRenderer());
		MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(ObjHandler.condenserMk2), new CondenserMK2ItemRenderer());
		MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(ObjHandler.dmPedestal), new PedestalItemRenderer());

		//Blocks
		ClientRegistry.bindTileEntitySpecialRenderer(AlchChestTile.class, new ChestRenderer());
		ClientRegistry.bindTileEntitySpecialRenderer(CondenserTile.class, new CondenserRenderer());
		ClientRegistry.bindTileEntitySpecialRenderer(CondenserMK2Tile.class, new CondenserMK2Renderer());
		ClientRegistry.bindTileEntitySpecialRenderer(DMPedestalTile.class, new PedestalRenderer());

		//Entities
		RenderingRegistry.registerEntityRenderingHandler(EntityWaterProjectile.class, new RenderSnowball(ObjHandler.waterOrb));
		RenderingRegistry.registerEntityRenderingHandler(EntityLavaProjectile.class, new RenderSnowball(ObjHandler.lavaOrb));
		RenderingRegistry.registerEntityRenderingHandler(EntityLootBall.class, new RenderSnowball(ObjHandler.lootBall));
		RenderingRegistry.registerEntityRenderingHandler(EntityMobRandomizer.class, new RenderSnowball(ObjHandler.mobRandomizer));
		RenderingRegistry.registerEntityRenderingHandler(EntityLensProjectile.class, new RenderSnowball(ObjHandler.lensExplosive));
		RenderingRegistry.registerEntityRenderingHandler(EntityNovaCatalystPrimed.class, new NovaCatalystRenderer());
		RenderingRegistry.registerEntityRenderingHandler(EntityNovaCataclysmPrimed.class, new NovaCataclysmRenderer());
		RenderingRegistry.registerEntityRenderingHandler(EntityFireProjectile.class, new RenderSnowball(ObjHandler.fireProjectile));
		RenderingRegistry.registerEntityRenderingHandler(EntitySWRGProjectile.class, new RenderSnowball(ObjHandler.windProjectile));
		RenderingRegistry.registerEntityRenderingHandler(EntityPEArrow.class, new RenderArrow());

		//AE2 cable model (client render id; no-op when AE is absent)
		AEClientSetup.register();
	}

	@Override
	public void registerClientOnlyEvents()
	{
		MinecraftForge.EVENT_BUS.register(new ToolTipEvent());
		MinecraftForge.EVENT_BUS.register(new TransmutationRenderingEvent());
		// 同一个实例注册到两条总线：MouseEvent 走 Forge 总线，ClientTickEvent 走 FML 总线，共享上升沿/去抖状态
		GuiSlotPickEvents pickEvents = new GuiSlotPickEvents();
		MinecraftForge.EVENT_BUS.register(pickEvents);
		FMLCommonHandler.instance().bus().register(pickEvents);
		FMLCommonHandler.instance().bus().register(new KeyPressEvent());
		FMLCommonHandler.instance().bus().register(new EngineerDescentHandler());
		FMLCommonHandler.instance().bus().register(new PickBlockEvents());
		// 同一个实例注册到两条总线：HUD 渲染走 Forge 总线，ClientTickEvent 走 FML 总线，共享同一条消息的计时
		MercurialHUD mercurialHUD = new MercurialHUD();
		MinecraftForge.EVENT_BUS.register(mercurialHUD);
		FMLCommonHandler.instance().bus().register(mercurialHUD);

		RenderEvents pr = new RenderEvents();
		MinecraftForge.EVENT_BUS.register(pr);
		FMLCommonHandler.instance().bus().register(pr);

		MinecraftForge.EVENT_BUS.register(new WandRenderer());
		MinecraftForge.EVENT_BUS.register(new WandHudOverlay());
		MinecraftForge.EVENT_BUS.register(new MercurialEyeRenderer());
		MinecraftForge.EVENT_BUS.register(new StarSectionPreviewRenderer());
		// 工业转化桌头顶那片法阵：与上一行同一个注册点、同一种事件（RenderWorldLastEvent）。缺 GT 时类体永不执行
		// （第一句就是 PeIndustrialTable#pe$enabled 的模组守卫），所以这里不需要额外的 isModLoaded 判断。
		MinecraftForge.EVENT_BUS.register(new PeIndustrialCircleRenderer());
		// 光学迷彩：隐身时把护甲模型整个压掉（RenderPlayerEvent.SetArmorModel，走 Forge 总线）
		MinecraftForge.EVENT_BUS.register(new CamouflageRenderHandler());
		// 宝石靴子的 FOV 闪跳修正：FOVUpdateEvent 由 EntityPlayerSP#getFOVMultiplier 末尾 post，
		// 位置在 EntityRenderer 的 0.5 平滑之前，所以改在这一层就等于改在误差进入平滑器之前
		MinecraftForge.EVENT_BUS.register(new GemFeetFovHandler());
		GemCruiseEffects cruiseEffects = new GemCruiseEffects();
		FMLCommonHandler.instance().bus().register(cruiseEffects);
		MinecraftForge.EVENT_BUS.register(cruiseEffects);
	}

	@Override
	public void initializeManual()
	{
		ManualPageHandler.init();
	}

	@Override
	public EntityPlayer getClientPlayer()
	{
		return FMLClientHandler.instance().getClientPlayerEntity();
	}

	@Override
	public boolean isJumpPressed()
	{
		return FMLClientHandler.instance().getClient().gameSettings.keyBindJump.getIsKeyPressed();
	}
}
