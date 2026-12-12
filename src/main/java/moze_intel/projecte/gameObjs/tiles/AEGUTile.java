package moze_intel.projecte.gameObjs.tiles;

import moze_intel.projecte.api.tile.IEmcAcceptor;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * AEGU（MK1/MK2 档）与 UEGA（MK3 档）的共同底座：产量、均分、绑定表、EMC 缓冲、GT 灌电。
 *
 * 每 tick 的顺序（用户口径「先进缓冲，GT 机器/能源仓判断当前 tick 电量不足时直接从缓冲拿电，
 * 防止跳电」）。缓冲是蓄水池，产量先进池子，两个下游再从池子里按需取：
 * 1. P = productionPerTick()（由下方收集器档次决定，见 {@link #EMC_PER_TICK_MK1}）；
 * 2. buffer = min(bufferCap, buffer + P)：产量全额入池，池满才丢弃；
 * 3. 分母只有一个：nTotal = nCond + nGt。凝聚阵与 GT 机器名额共用、均分也共用同一份分母
 *    （用户口径「名额共用」「先平分然后再把 EMC 转义为 EU 灌入 GT 机器」）；
 * 4. 凝聚阵：拿自己那一份 share = P / nTotal（EMC），余数 P % nTotal 按绑定原始顺序补给前几个，
 *    取电来源是缓冲，want = min(share, buffer)，acceptEMC(UNKNOWN, want) 按契约返回实际接受量，
 *    只扣 accepted；
 * 5. GT 机器阶段 A（均分配额）：每台同样拿自己那一份 share 折成的 EU，
 *    即 min(floor(share × 12.5), 容量-已存, 缓冲能支持的 EU)，只有 landed 才扣账；
 * 5. GT 机器阶段 B（缺口追加）：从轮转游标 gtCursor 起，把池里余量继续喂给还没吃饱的机器，
 *    直到池空或所有机器 room 用尽——这就是「防跳电」；
 * 6. 扣账一律向下取整（floor(eu × 2/25)），绝不凭空多发 EU；缓冲永不为负。
 *
 * 与旧版的区别：旧版把 GT 当成「从缓冲抽电的消费者」而缓冲只收残渣；新版产量先全额入池，
 * 谁要电谁从池里取，池子因此真的是「蓄水池」而不是垃圾桶。
 *
 * GT 是软依赖：本文件（外层类）不许出现任何 gregtech 类型——所有 GT 引用收在私有嵌套类 {@link Api} 里，
 * 范式抄 integration/helpers/NutritionHelper$Api（#ITEM2-13 的同一条纪律）：外层类的常量池里
 * 一个 gregtech.* 都没有，GT 缺席时本类照常加载。
 */
public class AEGUTile extends TileEntity
{
	/** 汇率：2 EMC = 25 EU，即 12.5 EU/EMC。全工程只此一处，改汇率只改这一行。 */
	public static final double EU_PER_EMC = 12.5;

	/**
	 * 下方为 MK1 时的产量：ceil(65536 / 12.5) = ceil(5242.88) = 5243 EMC/tick
	 * → 5243 × 12.5 = 65537.5 EU/tick ≈ 等效 2A LuV（LuV = 32768 EU/t，2A = 65536 EU/t）。
	 * 取 ceil 而非 floor 的原因：floor 只有 5242 × 12.5 = 65525 EU/t，差 11 EU 达不到 2A LuV。
	 */
	public static final long EMC_PER_TICK_MK1 = 5243L;

	/**
	 * 下方为 MK2 时的产量：ceil(2097152 / 12.5) = ceil(167772.16) = 167773 EMC/tick
	 * → 167773 × 12.5 = 2097162.5 EU/tick ≈ 等效 1A UHV（UHV = 2097152 EU/t）。
	 */
	public static final long EMC_PER_TICK_MK2 = 167773L;

	/**
	 * 下方为 MK3 时的产量，只给 UEGA 用：ceil(134217728 / 12.5) = ceil(10737418.24) = 10737419 EMC/tick
	 * → 10737419 × 12.5 = 134217737.5 EU/tick ≈ 等效 1A UMV（UMV = 134217728 EU/t）。
	 */
	public static final long EMC_PER_TICK_MK3 = 10737419L;

	/** AEGU 绑定上限 8：凝聚阵与 GT 机器共用同一张表、同一份名额。 */
	public static final int AEGU_MAX_BINDINGS = 8;

	/** AEGU 的 EMC 缓冲上限：int32 满量程。 */
	public static final int AEGU_EMC_BUFFER_CAP = Integer.MAX_VALUE;

	/** 绑定项。旧档没有类型字段，读出来一律按凝聚阵解释。 */
	private final List<Binding> bindings = new ArrayList<>(AEGU_MAX_BINDINGS);
	private int ticksExisted = 0;
	private boolean isActive = false;

	/** EMC 缓冲池。随 NBT 持久化，否则每次读档清零，玩家会以为缓冲里的电被吞了。 */
	private int emcBuffer = 0;

	/** 本 tick 真正交付出去的 EMC（含 GT 侧折算回来的部分），只用于刷新贴图状态。 */
	private double deliveredEmcThisTick = 0.0D;

	/**
	 * 阶段 B（缺口追加）的轮转游标：本 tick 从第几台 GT 机器开始喂。
	 *
	 * 存在这里＝AEGUTile 的实例字段，**跨 tick 持久、不进 NBT**：读档后归 0，只影响一轮里
	 * 「谁先拿」的顺序，不影响总量与任何守恒（阶段 B 每次都只花缓冲里实际存在的余量）。
	 * 不加这个游标，第一台机器会用自己的大 room 把缓冲一口吃光，UEGA 的 64 台绑定里
	 * 后 63 台永远拿不到追加电，用户要的「防跳电」就只保住了第一台。
	 */
	private int gtCursor = 0;

	@Override
	public void updateEntity()
	{
		if (worldObj.isRemote) return; // 客户端不跑逻辑，只跟 meta 走
		ticksExisted++;
		deliveredEmcThisTick = 0.0D;

		// 每 20 Tick (1秒) 进行一次自检
		if (ticksExisted % 20 == 0)
		{
			validateEnvironment();
		}

		// 未激活（下方不是本档认可的收集器）：不产 EMC，也不烧缓冲
		if (!isActive)
		{
			refreshMetaState();
			return;
		}

		long produced = productionPerTick();
		if (produced <= 0L)
		{
			refreshMetaState();
			return;
		}

		// ① 产量 P 全额进缓冲（先进池子，再由各下游按需取）。
		//    room 先算再 min，与 min(cap, buffer + P) 等价，但 cap 贴近 Long.MAX_VALUE 时不会把
		//    buffer + P 加溢出。缓冲满 ⇒ room = 0 ⇒ 本 tick 的产量被丢弃（「缓冲满则丢弃」）。
		//
		// ★ 这一步必须排在 bindings.isEmpty() 之前：怀表这类外部消费者的绑定记在
		//   TimeWatchPlayerData（玩家数据）里，本方块看不见它 —— 只绑怀表时 bindings 恒空，
		//   若把入池也挡在 isEmpty 后面，缓存永远是 0，怀表每 tick 都只能抽到 0。
		long buffer = getEmcBuffer();
		long room = bufferCap() - buffer;
		if (room > 0L) buffer += Math.min(room, produced);

		// 什么都没绑：只攒不进分发。必须写回缓冲，否则本 tick 的产量白算（下面 return 前没有第二次写入）。
		// produced / nTotal 的除法在本次 return 之后，nTotal 必 > 0，不存在除零。
		if (bindings.isEmpty())
		{
			setEmcBuffer(buffer);
			refreshMetaState();
			return;
		}

		// 先快照再分配：acceptEMC / 灌电都可能间接触发方块更新（GT 机器炸机拆方块 →
		// onNeighborBlockChange → validateEnvironment → 就地解绑），按下标遍历活列表会 IndexOutOfBounds。
		// 快照后即使绑定表在 tick 中途变短，本轮也只是把 EMC 发给一个已经不存在的目标
		// （getTileEntity 返回 null → accepted 0 / inject 返 0），既不崩也不丢账。
		Binding[] snapshot = bindings.toArray(new Binding[bindings.size()]);

		// 按类型计数并分拣：凝聚阵与 GT 机器**名额共用、分母也共用**。
		int nCond = 0;
		int nGt = 0;
		for (Binding binding : snapshot)
		{
			if (binding.gtMachine) nGt++;
			else nCond++;
		}
		List<Binding> gtTargets = new ArrayList<>(nGt);
		for (Binding binding : snapshot)
		{
			if (binding.gtMachine) gtTargets.add(binding);
		}

		// ★ 唯一的分母：nTotal = nCond + nGt。
		//   两组各按「P ÷ 本组人数」分，合计需求会变成 ≈ 2P，而池子每 tick 只进 P：先跑的那一组
		//   必然把池子抽干，另一组永远拿不到（旧版就是这个 bug：8 凝聚阵 + 8 台机器时 GT 侧近似恒为 0）。
		//   按 nTotal 分，全部绑定项的份额之和恒等于 P，谁也不会被饿死，顺序遂不再敏感。
		int nTotal = nCond + nGt;
		long share = produced / nTotal;               // 整除的商
		long remainder = produced - share * nTotal;   // 等价 produced % nTotal，恒 0 <= remainder < nTotal

		// ② 凝聚阵：拿自己那一份 share（EMC）。余数按 snapshot 原始顺序补给前 remainder 个绑定项
		//    ——跨两类一起数，不在凝聚阵内部单独补（否则 GT 机器那一份应得的余数会被漏掉）。
		if (nCond > 0 && buffer > 0L)
		{
			int index = 0;
			for (Binding binding : snapshot)
			{
				long portion = share + (index < remainder ? 1L : 0L);
				index++;
				if (binding.gtMachine) continue;
				long want = Math.min(portion, buffer);   // 缓冲是唯一来源
				if (want <= 0L) continue;

				double accepted = 0.0D;
				TileEntity te = worldObj.getTileEntity(binding.x, binding.y, binding.z);
				if (te instanceof IEmcAcceptor)
				{
					// acceptEMC 的返回值就是「实际接受量」（IEmcAcceptor:16-20 的契约原文：
					// "@return The amount actually accepted"），所以扣账只扣这一部分。
					accepted = ((IEmcAcceptor) te).acceptEMC(ForgeDirection.UNKNOWN, want);
				}
				// 缓冲按整 EMC 记账：accepted 只有自定义 acceptor 才带小数，floor 只会少扣、不会扣成负数。
				long spent = (long) Math.floor(accepted);
				if (spent > 0L)
				{
					buffer -= Math.min(buffer, spent);
					deliveredEmcThisTick += spent;
				}
			}
		}

		// ③ 阶段 A（均分配额）：每台 GT 机器拿的也是自己那一份 share 折成的 EU，不是「P ÷ GT 台数」
		//    ——分母同样只有 nTotal 一个。配额再受缓冲余量与机器 room 约束。
		if (nGt > 0)
		{
			int index = 0;
			for (Binding binding : snapshot)
			{
				long portion = share + (index < remainder ? 1L : 0L);
				index++;
				if (!binding.gtMachine) continue;
				if (buffer <= 0L) break;
				long euWanted = Math.min(emcToEu(portion), emcToEu(buffer)); // 份额与缓冲余量取小
				if (euWanted <= 0L) break;
				// GT 侧接口没有 tier 校验、不炸机；injectEnergyUnits 会按输入电压校验后 doExplosion，禁用。
				buffer -= Math.min(buffer, chargeLandedEu(injectEu(binding, euWanted)));
			}
		}

		// ④ 阶段 B（缺口追加，用户点名的「防跳电」）：把缓冲余量继续喂给还没吃饱的机器。
		//    轮转游标 gtCursor 让「谁排第一」跨 tick 均摊——不轮转的话，第一台机器会靠自己的大 room
		//    把整个缓冲一口吃掉，后面 63 台（UEGA 上限 64）永远拿不到，防跳电就退化成只保第一台。
		//    这是本设计唯一牺牲掉的「严格优先级」：单 tick 内不再保证第一台优先，换跨 tick 均摊。
		if (nGt > 0)
		{
			int start = (int) (gtCursor % nGt);
			int processed = 0;
			for (int k = 0; k < nGt; k++)
			{
				if (buffer <= 0L) break;
				Binding binding = gtTargets.get((start + k) % nGt);
				processed++;
				// inject 内部已把请求量 clamp 到 min(请求量, getEUCapacity() - getStoredEU())，所以这里传
				// 「缓冲能支持的全额」就等于 min(room 剩余, 缓冲能支持的 EU)，不必再单独问一次容量。
				buffer -= Math.min(buffer, chargeLandedEu(injectEu(binding, emcToEu(buffer))));
			}
			// 至少前进一格：缓冲在 k=0 就耗尽（processed = 0）时也照样轮转，否则下一 tick 还是同一台先拿。
			gtCursor = (gtCursor + Math.max(1, processed)) % nGt;
		}

		setEmcBuffer(buffer);   // 写回时再 clamp 一次 [0, cap]
		refreshMetaState();
	}

	public void validateEnvironment()
	{
		isActive = hasCollectorBelow();

		if (isActive)
		{
			// 校验绑定项是否还有效：凝聚阵认 CondenserTile，GT 机器认 BaseMetaTileEntity。
			// 方块被拆掉（te == null）或换成了别的东西，就地解绑——GT 机器被拆掉能自动掉绑。
			// 但「区块没加载」不等于「方块被拆掉」：那条判据在下面先放行，见 blockExists 那段。
			Iterator<Binding> iterator = bindings.iterator();
			while (iterator.hasNext())
			{
				Binding binding = iterator.next();

				// 目标所在区块未加载时 getTileEntity 恒返回 null，而 null 在下面会被判成「方块被拆了」，
				// 绑定就被静默删掉——UEGA 同维度不限距离后目标必然远到区块早已卸载，这条不改则功能等于没做。
				// 区块未加载 ⇒ 跳过这一条、不删，等它加载后的下一轮（20 tick 后）再正常校验。
				// blockExists 只查 loadedChunkHashMap（ChunkProviderServer#chunkExists:66-69），纯 map 查询，
				// 不触发任何区块加载；越界 y 直接答 false（World#blockExists:417-420），同样只跳过不删。
				if (!worldObj.blockExists(binding.x, binding.y, binding.z)) continue;

				TileEntity te = worldObj.getTileEntity(binding.x, binding.y, binding.z);
				boolean stillValid = binding.gtMachine
					? isGtMachineTile(te)
					: te instanceof CondenserTile; // 包括 CondenserMK2Tile
				if (!stillValid)
				{
					iterator.remove();
					this.markDirty();
				}
			}
		}

		refreshMetaState();
	}

	/**
	 * 下方那格收集器的档次：0 = 没有收集器，1/2/3 = MK1/MK2/MK3。
	 *
	 * 为什么用 getClass() 精确比而不是 instanceof：CollectorMK2Tile 与 CollectorMK3Tile
	 * 都是 extends CollectorMK1Tile（CollectorMK2Tile.java:5 / CollectorMK3Tile.java:5），
	 * 所以 instanceof CollectorMK1Tile 对 MK2/MK3 也返回 true——用它判断会把 MK3 认成 MK1，
	 * AEGU 就会去吃它明确不该接受的 MK3。精确类比「先判 MK3 再判 MK2 再判 MK1」更硬：
	 * 那种写法只在当前继承树成立，将来任何人加一个 CollectorMK4Tile extends CollectorMK3Tile，
	 * UEGA 就会静默把 MK4 当 MK3 吃下去；精确类比对未知子类一律答 0（不接受），失效方向是安全的。
	 */
	protected int collectorTierBelow()
	{
		return collectorTier(worldObj.getTileEntity(xCoord, yCoord - 1, zCoord));
	}

	/** 按精确类判定收集器档次，见 {@link #collectorTierBelow()} 的理由。 */
	protected static int collectorTier(TileEntity te)
	{
		if (te == null) return 0;
		Class<?> clazz = te.getClass();
		if (clazz == CollectorMK1Tile.class) return 1;
		if (clazz == CollectorMK2Tile.class) return 2;
		if (clazz == CollectorMK3Tile.class) return 3;
		return 0;
	}

	/** 本档认可的收集器档次：AEGU = MK1/MK2（不含 MK3），UEGA 覆写成只认 MK3。 */
	protected boolean acceptsCollectorTier(int tier)
	{
		return tier == 1 || tier == 2;
	}

	/** 下方有没有本档认可的收集器。没有就不产出（贴图 0 = error 态）。 */
	public boolean hasCollectorBelow()
	{
		return acceptsCollectorTier(collectorTierBelow());
	}

	/**
	 * 下方放了收集器但不是本档认可的那款（例如 AEGU 下面放 MK3）。
	 * 贴图同样是 0 = error 态、同样不产出，但要给玩家「放错了」而不是「没放」的文案。
	 */
	public boolean hasWrongCollectorBelow()
	{
		int tier = collectorTierBelow();
		return tier != 0 && !acceptsCollectorTier(tier);
	}

	/**
	 * 聊天文案的 lang 键前缀：AEGU = "pe.aegu"，UEGA 覆写成 "pe.uega"。
	 * 绑定/失败文案发生在 PlayerEvents（不在本类），那边手里只有 tile 实例、没有方块实例，
	 * 所以前缀由 tile 自己报，而不是在事件里按方块类型分支——加第三种型号时只改各自 tile 的这一行。
	 */
	public String messagePrefix()
	{
		return "pe.aegu";
	}

	/** 本档当前的每 tick 产量。收集器档次不对时返回 0。 */
	protected long productionPerTick()
	{
		switch (collectorTierBelow())
		{
			case 1: return EMC_PER_TICK_MK1;
			case 2: return EMC_PER_TICK_MK2;
			default: return 0L;
		}
	}

	/** 本档的绑定上限：AEGU = 8，UEGA 覆写成 64。凝聚阵与 GT 机器共用这一份名额。 */
	protected int maxBindings()
	{
		return AEGU_MAX_BINDINGS;
	}

	/** 本档的 EMC 缓冲上限。 */
	protected long bufferCap()
	{
		return AEGU_EMC_BUFFER_CAP;
	}

	/** 当前缓冲余额。UEGA 覆写成自己的 long 字段。 */
	protected long getEmcBuffer()
	{
		return emcBuffer;
	}

	/** 写缓冲，含 0..cap 的 clamp。UEGA 覆写成自己的 long 字段。 */
	protected void setEmcBuffer(long value)
	{
		emcBuffer = (int) Math.max(0L, Math.min((long) AEGU_EMC_BUFFER_CAP, value));
	}

	/**
	 * 从 EMC 缓冲里取走最多 {@code maxEmc} EMC，返回<b>实际取走量</b>（0 = 没取到）。
	 *
	 * 给外部动力源用（{@code TimeWatch.siphonEmc} 把 AEGU/UEGA 当动力源抽能，每秒一轮）：
	 * 缓冲是唯一来源，读写一律走 {@link #getEmcBuffer()} / {@link #setEmcBuffer(long)} 这对虚方法，
	 * 所以 AEGU 的 int32 池与 UEGA 的 long 池各自自动正确，子类不必再覆写本方法。
	 * 只负责「取多少、扣多少」，不参与 tick 内的分配算法（{@link #updateEntity} 的份额/轮转全不动），
	 * 也不会把缓冲取成负数：taken = min(buffer, maxEmc) 且 buffer > 0，写回时 setEmcBuffer
	 * 还会再 clamp 一次 [0, cap]。
	 *
	 * @param maxEmc 本次最多取走的 EMC；&lt;= 0 或缓冲为空时返回 0
	 */
	public long withdrawEmc(long maxEmc)
	{
		if (maxEmc <= 0L) return 0L;

		long buffer = getEmcBuffer();
		if (buffer <= 0L) return 0L;

		long taken = Math.min(buffer, maxEmc);
		if (taken <= 0L) return 0L;

		setEmcBuffer(buffer - taken);
		return taken;
	}

	/*
	 * 以下是四个「只读展示」访问器，给 gameObjs.blocks 包（不同包）读不到 protected 实现用：
	 * 方块类要在右键/WAILA 里显示缓冲与绑定数，但不能因此把 setEmcBuffer 那半边也放开。
	 * 只增读、不动写，所以可写面没有扩大；UEGA 覆写 getEmcBuffer/bufferCap/productionPerTick/
	 * maxBindings，这四行会自动跟着多态走，不需要在子类再写一遍。
	 */

	/** 当前缓冲余额（展示用，只读）。 */
	public long emcBufferForDisplay()
	{
		return getEmcBuffer();
	}

	/** 本档缓冲上限（展示用，只读）。 */
	public long emcBufferCapForDisplay()
	{
		return bufferCap();
	}

	/** 本 tick 产量；收集器档次不对时为 0（展示用，只读）。 */
	public long productionPerTickForDisplay()
	{
		return productionPerTick();
	}

	/** 当前绑定数（展示用，只读）。 */
	public int boundCountForDisplay()
	{
		return bindings.size();
	}

	/** 本档绑定上限（展示用，只读）。 */
	public int maxBindingsForDisplay()
	{
		return maxBindings();
	}

	/** 缓冲的 NBT 键。UEGA 覆写成 "UEGAEmcBuffer"，避免两种方块互相当成对方的存档。 */
	protected String emcBufferNbtKey()
	{
		return "AEGUEmcBuffer";
	}

	/**
	 * 一笔「真正进了 GT 机器的 EU」的扣账：返回应从缓冲里扣掉的 EMC（floor(eu × 2/25)），
	 * 顺手累加本 tick 的交付量给贴图状态用。
	 * 调用点必须用 {@code Math.min(buffer, 返回值)} 再减，保证缓冲永不为负。
	 */
	private long chargeLandedEu(long euLanded)
	{
		if (euLanded <= 0L) return 0L;
		deliveredEmcThisTick += euLanded / EU_PER_EMC;
		return euToEmcSpent(euLanded);
	}

	/** EMC → EU：floor(emc × 12.5)。整数 25/2 运算，不经过 double，天然向下取整、绝不多发一个 EU。 */
	protected static long emcToEu(long emc)
	{
		if (emc <= 0L) return 0L;
		// 饱和：UEGA 的 cap 在 Long.MAX_VALUE 附近，emc × 25 会溢出成负数，反而「多发」EU。
		if (emc > Long.MAX_VALUE / 25L) return Long.MAX_VALUE / 2L;
		return (emc * 25L) / 2L;
	}

	/**
	 * EU → EMC：floor(eu × 2 / 25)，扣账方向向下取整即「绝不凭空多发 EU」。
	 * 写成 (eu/25)*2 + (eu%25)*2/25 而不是 eu*2/25，是为了 eu 很大时也不溢出。
	 */
	protected static long euToEmcSpent(long eu)
	{
		if (eu <= 0L) return 0L;
		return (eu / 25L) * 2L + ((eu % 25L) * 2L) / 25L;
	}

	/** 旧签名保留：等价于 {@code bindTarget(cx, cy, cz, false)}，旧调用点不用改。 */
	public boolean bindCondenser(int cx, int cy, int cz)
	{
		return bindTarget(cx, cy, cz, false);
	}

	/** 绑定一个目标。gtMachine=true 记 GT 机器，false 记凝聚阵；两者共用同一个上限（8 / 64）。 */
	public boolean bindTarget(int cx, int cy, int cz, boolean gtMachine)
	{
		if (bindings.size() >= maxBindings()) return false; // 名额满

		for (Binding binding : bindings)
		{
			if (binding.x == cx && binding.y == cy && binding.z == cz) return false; // 防止重复绑定
		}

		bindings.add(new Binding(cx, cy, cz, gtMachine));
		this.markDirty();
		validateEnvironment(); // 绑定成功后立刻校验一次，让待机贴图瞬间变成开机贴图
		return true;
	}

	/**
	 * 该坐标是否已经在本方块的绑定表里。给 PlayerEvents 判「这次右键是解绑还是绑定」用：
	 * 判定必须由 tile 自己回答，事件层不许去遍历私有的 bindings 列表。
	 */
	public boolean isBoundTo(int cx, int cy, int cz)
	{
		for (Binding binding : bindings)
		{
			if (binding.x == cx && binding.y == cy && binding.z == cz) return true;
		}
		return false;
	}

	/**
	 * 解除该坐标的绑定，返回是否真的删掉了一条。
	 *
	 * 只按坐标删、不校验 {@link Binding#gtMachine}：同一坐标不可能既是凝聚阵又是一台 GT 机器，
	 * 而且调用点（PlayerEvents）手里只有坐标——让调用点先猜类型再删，只会给「删不掉」留余地。
	 * 命中即删，顺带把标记原样丢弃，不做「按类型改名再留一条」这类改写。
	 *
	 * markDirty + validateEnvironment 与 {@link #bindTarget} 对称：解绑后三态贴图要立刻从
	 * 开机色退回待机色（bindings 为空 ⇒ computeMetaState 返回 1，见 {@link #computeMetaState()}）。
	 */
	public boolean unbindTarget(int cx, int cy, int cz)
	{
		Iterator<Binding> iterator = bindings.iterator();
		while (iterator.hasNext())
		{
			Binding binding = iterator.next();
			if (binding.x == cx && binding.y == cy && binding.z == cz)
			{
				iterator.remove();
				this.markDirty();
				validateEnvironment();
				return true;
			}
		}
		return false;
	}

	private int countBindings(boolean gtMachines)
	{
		int n = 0;
		for (Binding binding : bindings)
		{
			if (binding.gtMachine == gtMachines) n++;
		}
		return n;
	}

	/**
	 * 三态 meta：0 = 无（合格）收集器，1 = 待机，2 = 运行中。语义与 AEGU 旧版完全一致，没有新增取值。
	 *
	 * 「运行中」现在只看「本 tick 有没有真的交付出去东西」，不再看缓冲余额：新分配口径下缓冲只是
	 * 没交付余量的垃圾桶（不再回灌 GT），拿余额当运行标志会让一台被拆光的机器把贴图钉死在开机色。
	 */
	private int computeMetaState()
	{
		if (!isActive) return 0;                        // 0 = 没有本档认可的收集器
		if (bindings.isEmpty()) return 1;               // 1 = 有收集器但没绑定机器
		return deliveredEmcThisTick > 0.0D ? 2 : 1;     // 2 = 本 tick 真的送出去了 EMC/EU
	}

	private void refreshMetaState()
	{
		int currentState = worldObj.getBlockMetadata(xCoord, yCoord, zCoord);
		int newState = computeMetaState();

		// 如果状态发生变化，通知世界更新 Meta，标识 3 会同步给客户端并触发区块重绘
		if (currentState != newState)
		{
			worldObj.setBlockMetadataWithNotify(xCoord, yCoord, zCoord, newState, 3);
		}
	}

	/**
	 * 往一台 GT 机器灌 euWanted EU，返回真正进去的量。
	 * GT 缺席时 {@link Api} 的类解析失败抛 NoClassDefFoundError（属于 LinkageError），这里吃掉——
	 * AEGU/UEGA 照常跑，只是没有 GT 可灌。范式：TimeWatch.java:767-777 的
	 * {@code try { ... instanceof BaseMetaTileEntity ... } catch (LinkageError e)}。
	 */
	private long injectEu(Binding binding, long euWanted)
	{
		if (euWanted <= 0L) return 0L;
		try
		{
			return Api.inject(worldObj.getTileEntity(binding.x, binding.y, binding.z), euWanted);
		}
		catch (LinkageError gtAbsent)
		{
			return 0L;
		}
	}

	/** 这一格是不是一台 GT 机器。给自检与 PlayerEvents(PlayerEvents.java:186) 用；GT 缺席时恒 false。 */
	public static boolean isGtMachineTile(TileEntity te)
	{
		if (te == null) return false;
		try
		{
			return Api.isGtMachine(te);
		}
		catch (LinkageError gtAbsent)
		{
			return false;
		}
	}

	/**
	 * 读缓冲，兼容两种存档形态：
	 * - 新档：{@link #writeToNBT} 写的是 NBTTagLong（AEGU 的 int 也在 long 里精确无损）；
	 * - 旧档：老版本 AEGUEmcBuffer 是 double（缓冲原本就是 double 字段），没有 long 标签。
	 * NBTTagCompound.getDouble 的 "99 = 任意数值型" 分支对 int/long/float/double 都能取值，
	 * 所以旧 double 档直接读回来；再兜掉 NaN/Infinity（手改档、旧版算术溢出会留下这两个值），
	 * 读档路径不会抛异常。
	 */
	private static long readEmcBuffer(NBTTagCompound nbt, String key)
	{
		if (nbt.hasKey(key, 4)) return Math.max(0L, nbt.getLong(key)); // 4 = NBTTagLong，新档
		double raw = nbt.getDouble(key);                               // 旧档 double
		if (Double.isNaN(raw) || Double.isInfinite(raw) || raw <= 0.0D) return 0L;
		return (long) Math.min((double) Long.MAX_VALUE, raw);
	}

	@Override
	public void readFromNBT(NBTTagCompound nbt)
	{
		super.readFromNBT(nbt);
		bindings.clear();
		NBTTagList list = nbt.getTagList("BoundCondensers", 10);
		for (int i = 0; i < list.tagCount(); i++)
		{
			NBTTagCompound subNBT = list.getCompoundTagAt(i);
			// 旧档条目只有 X/Y/Z、没有 "Gt" 标签：getBoolean 对它返回 false，于是旧绑定全部按凝聚阵
			// 解释——旧存档不丢绑定，行为与升级前完全一致。
			bindings.add(new Binding(
				subNBT.getInteger("X"),
				subNBT.getInteger("Y"),
				subNBT.getInteger("Z"),
				subNBT.getBoolean("Gt")));
		}
		setEmcBuffer(readEmcBuffer(nbt, emcBufferNbtKey()));
	}

	@Override
	public void writeToNBT(NBTTagCompound nbt)
	{
		super.writeToNBT(nbt);
		NBTTagList list = new NBTTagList();
		for (Binding binding : bindings)
		{
			NBTTagCompound subNBT = new NBTTagCompound();
			subNBT.setInteger("X", binding.x);
			subNBT.setInteger("Y", binding.y);
			subNBT.setInteger("Z", binding.z);
			// 与 readFromNBT 的 getBoolean("Gt") 对称；凝聚阵写 false，恰好等于旧档的「无此标签」
			subNBT.setBoolean("Gt", binding.gtMachine);
			list.appendTag(subNBT);
		}
		nbt.setTag("BoundCondensers", list);
		// 统一写 long：AEGU 的 int 在 long 里精确无损，UEGA 的 long 也不会被 double 吃掉低位。
		// 读侧 readEmcBuffer 同时认旧档的 double，读写不要求同类型、但要求同一次取用的是同一个键。
		nbt.setLong(emcBufferNbtKey(), getEmcBuffer());
	}

	/** 一个绑定项：坐标 + 类型。旧档没有类型字段，读出来一律是凝聚阵。 */
	private static final class Binding
	{
		final int x;
		final int y;
		final int z;
		final boolean gtMachine;

		Binding(int x, int y, int z, boolean gtMachine)
		{
			this.x = x;
			this.y = y;
			this.z = z;
			this.gtMachine = gtMachine;
		}
	}

	/**
	 * GT 软依赖隔离层。范式抄 integration/helpers/NutritionHelper$Api（#ITEM2-13 那条「某一版独有
	 * 的类只许出现在嵌套 Api 里」的纪律）：外层 AEGUTile 的常量池里一个 gregtech.* 都没有，
	 * 所以 GT 缺席时 AEGUTile 照常加载，只有真正执行到电注入那一刻才会 NoClassDefFoundError，
	 * 外面那层 catch (LinkageError) 把它退化成「没有 GT → 不灌电」。
	 * 故意不 import：内联全限定名，让「本文件不依赖 GT」在 import 区一眼可见（04 册 #GUARD-12 同一判据）。
	 */
	private static final class Api
	{
		private Api() {}

		static boolean isGtMachine(TileEntity te)
		{
			return te instanceof gregtech.api.metatileentity.BaseMetaTileEntity;
		}

		/**
		 * 把 euWanted EU 灌进 BaseMetaTileEntity，返回真正进去的量（0 = 不是 GT 机器 / 已满 / 没数据）。
		 *
		 * 签名已用 javap 核过（GT5-Unofficial-5.09.51.482-dev.jar）：
		 * <pre>
		 * public boolean increaseStoredEnergyUnits(long, boolean);
		 * public long getStoredEU();
		 * public long getEUCapacity();
		 * public long injectEnergyUnits(ForgeDirection, long, long);
		 * </pre>
		 *
		 * 为什么必须自己 clamp：increaseStoredEnergyUnits 的两个参数都不做截断。
		 * GT5U 源码 BaseMetaTileEntity.java:1019-1026 ——
		 * <pre>
		 * if (getStoredEU() &lt; getEUCapacity() || aIgnoreTooMuchEnergy) {
		 *     setStoredEU(mMetaTileEntity.getEUVar() + aEnergy);
		 *     return true;
		 * }
		 * return false;
		 * </pre>
		 * 它只判「已满就拒」，一旦没满就把 aEnergy 原样加上去；而 setStoredEU(:1199-1204) 只把负数
		 * 夹到 0，不夹上限。传 aIgnoreTooMuchEnergy=true 只是连「已满就拒」那个分支也绕过，让请求量
		 * 直接写穿 getEUCapacity()。所以：
		 *   1. 先显式 clamp 到 min(请求量, getEUCapacity() - getStoredEU())，超容量部分丢弃；
		 *   2. 第二个参数传 false —— 上面刚保证 room &gt; 0，走正常分支即可，不给自己留绕过容量的余地。
		 * 不用 injectEnergyUnits：那条按输入电压 tier 校验，过压直接 doExplosion。
		 */
		static long inject(TileEntity te, long euWanted)
		{
			if (!(te instanceof gregtech.api.metatileentity.BaseMetaTileEntity)) return 0;

			gregtech.api.metatileentity.BaseMetaTileEntity base =
				(gregtech.api.metatileentity.BaseMetaTileEntity) te;

			long capacity = base.getEUCapacity(); // canAccessData() 为假时返回 0
			if (capacity <= 0) return 0;

			long room = capacity - base.getStoredEU(); // getStoredEU 内部已按 capacity clamp，room >= 0
			if (room <= 0) return 0;

			long eu = Math.min(euWanted, room); // ← 显式容量 clamp：超出 getEUCapacity() 的部分丢弃
			if (eu <= 0) return 0;

			return base.increaseStoredEnergyUnits(eu, false) ? eu : 0;
		}
	}
}
