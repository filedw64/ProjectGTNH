package moze_intel.projecte.gameObjs.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/**
 * 不朽掉落物：红物质钉头锤、红物质拳剑、宝石套装四件掉在地上时用的实体。
 *
 * <p>这些物品是终局产物，掉进岩浆/被炸/过期消失都属于无法接受的损失。三条行为各自独立：
 * <ol>
 *   <li><b>永不过期</b>——{@code EntityItem.onUpdate} 末尾是「{@code age >= lifespan} 就 setDead」，
 *       见 MCP 源码 {@code EntityItem.java:42}（{@code lifespan = 6000}）与 {@code :155}（{@code ++age}）、
 *       {@code :159}（判死）。每 tick 把 {@code age} 归零，那个判死分支永远不成立。</li>
 *   <li><b>任何伤害都销毁不了</b>——火焰/岩浆（{@code inFire}/{@code lava}）、爆炸、仙人掌最终都归到
 *       {@code attackEntityFrom}，见 {@code EntityItem.java:280}（{@code dealFireDamage} 也走
 *       {@code attackEntityFrom(DamageSource.inFire, ...)}）。恒 {@code false} 即全部免疫。</li>
 *   <li><b>不进燃烧态</b>——{@code Entity.setFire} 只置 {@code fire} 计时器，实体会一直冒火并每 tick 掉血。</li>
 * </ol>
 *
 * <p><b>{@code /kill} 仍然有效</b>：指令走的是 {@code Entity.setDead()}，不经过 {@code attackEntityFrom}，
 * 所以这里的手术切不到管理员手段——这是刻意的（否则台上一条指令就删不掉的实体是运维灾难）。
 *
 * <p><b>没有被覆盖的销毁路径</b>：掉到 Y &lt; -64 的虚空里会走 {@code Entity.onEntityUpdate} 的
 * {@code this.kill()}（MCP 源码 {@code Entity.java:508}），也就是 {@code setDead()}。这条与 {@code /kill}
 * 共用同一个出口，堵它就必须动 {@code setDead}，那会同时让 {@code /kill} 失效，所以故意不覆盖。
 */
public class EntityImmortalItem extends EntityItem
{
	public EntityImmortalItem(World world)
	{
		super(world);
	}

	public EntityImmortalItem(World world, double x, double y, double z, ItemStack stack)
	{
		super(world, x, y, z, stack);
	}

	/**
	 * Forge 的 {@code Item.hasCustomEntity} 路径用这个：把原 {@code EntityItem} 的位置与运动接过来再顶替它。
	 * 调用点在 {@code ForgeInternalHandler.onEntityJoinWorld}（{@code EntityJoinWorldEvent}）——
	 * 那里先 {@code entity.setDead()}，再把 {@code createEntity} 的返回值加进世界。
	 *
	 * <p>{@code delayBeforeCanPickup} 必须一起接过来，否则扔出来的一瞬间就能被自己捡回去
	 * （原实体是 {@code EntityItem} 的 10 tick 拾取延迟，新实体默认是 0）。
	 */
	public EntityImmortalItem(World world, Entity original, ItemStack stack)
	{
		super(world, original.posX, original.posY, original.posZ, stack);
		this.motionX = original.motionX;
		this.motionY = original.motionY;
		this.motionZ = original.motionZ;
		this.setEntityItemStack(stack);

		if (original instanceof EntityItem)
		{
			this.delayBeforeCanPickup = ((EntityItem) original).delayBeforeCanPickup;
		}
	}

	/**
	 * 每 tick 归零 {@code age}，且必须<b>在</b> {@code super.onUpdate()} <b>之前</b>：父类是在自己末尾
	 * 先把 {@code ++this.age} 做了、紧接着判 {@code age >= lifespan}（{@code EntityItem.java:155/:159}），
	 * 所以这个赋值只有落在 {@code super} 之前才赶得上；放在后面同样能压住计数，但会让寿命判定永远读到
	 * "刚满 6000 之前"的旧值，语义上不如前置干净。
	 */
	@Override
	public void onUpdate()
	{
		this.age = 0;
		super.onUpdate();
	}

	/**
	 * 伤害全免。返回 {@code false} 表示「没被打中」，{@code EntityItem} 原本的掉血/销毁逻辑（
	 * {@code EntityItem.java:288}）不会被走到。
	 *
	 * <p>注意：{@code /kill} 用的是 {@code setDead()}，不经过这个方法，所以管理员手段不受影响。
	 */
	@Override
	public boolean attackEntityFrom(net.minecraft.util.DamageSource source, float amount)
	{
		return false;
	}

	/**
	 * 空实现：不点燃。父类 {@code Entity.setFire}（{@code Entity.java:545}）只置燃烧计时器，留着它的话
	 * 泡在岩浆里会持续冒火并每 tick 触发一次火焰伤害判定，视觉和逻辑都是噪音。
	 */
	@Override
	public void setFire(int seconds) {}
}
