package moze_intel.projecte.utils;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.AnnotationNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;

/**
 * Reads the compiled classes instead of calling them. What this guards is not behaviour but the two decisions that would
 * be silently wrong and only show up in game: which vanilla path the cross dimension teleport takes, and which of the
 * two copies (panel, container) is doing the drawing and the moving. Neither is reachable from a unit test without a
 * client and a running server, so the bytecode is the evidence.
 */
public class PeTargetNavWiringTest {

    private static final String NAV = "moze_intel/projecte/utils/PeTargetNav";
    private static final String PANEL = "moze_intel/projecte/integration/ae2/InterfacePanel";
    private static final String CONTAINER = "moze_intel/projecte/integration/ae2/TerminalContainer";
    private static final String SCM = "net/minecraft/server/management/ServerConfigurationManager";
    private static final String HANDLER = "net/minecraft/network/NetHandlerPlayServer";
    private static final String PLAYER_MP = "net/minecraft/entity/player/EntityPlayerMP";
    private static final String ENTITY = "net/minecraft/entity/Entity";
    private static final String SIDE_ONLY = "Lcpw/mods/fml/relauncher/SideOnly;";

    /** {@code teleport(EntityPlayerMP, int, int, int, int)}: four ints after the player, and a boolean answer. */
    private static final String TELEPORT_DESC = "(L" + PLAYER_MP + ";IIII)Z";
    private static final String FACE_MP_DESC = "(L" + PLAYER_MP + ";DDD)V";

    /** Reads a class file off the test classpath; nothing is loaded, so appeng's client classes need not be present. */
    private static ClassNode read(String internalName) throws Exception {
        try (InputStream in = PeTargetNavWiringTest.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            assertNotNull("bytecode of " + internalName + " is not on the test classpath", in);
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    @Test
    public void crossDimensionTeleportGoesThroughTheServerConfigurationManager() throws Exception {
        MethodNode teleport = method(read(NAV), "teleport", TELEPORT_DESC);
        List<MethodInsnNode> calls = calls(teleport);
        int transfer = indexOf(calls, SCM, "transferPlayerToDimension");
        int relocate = indexOf(calls, HANDLER, "setPlayerLocation");
        assertTrue(NAV + ".teleport never calls " + SCM + ".transferPlayerToDimension: a dimension change would skip the "
                + "world list, the player list, the item in world manager and PlayerChangedDimensionEvent", transfer >= 0);
        assertTrue(NAV + ".teleport never calls " + HANDLER + ".setPlayerLocation: after S07PacketRespawn the client "
                + "would stay on the coordinate the teleporter picked", relocate >= 0);
        // The order is the whole point: the move first, then the landing spot on top of it.
        assertTrue("the landing packet must be sent after the dimension transfer (transfer@" + transfer + ", locate@"
                + relocate + ")", transfer < relocate);
        // Same dimension keeps the vanilla move, which is what "behaviour unchanged" means for this path.
        assertTrue(NAV + ".teleport no longer uses " + PLAYER_MP + ".setPositionAndUpdate for the same dimension case",
                indexOf(calls, PLAYER_MP, "setPositionAndUpdate") >= 0);
        // And the same dimension half turns the player, through the server side faceTarget.
        assertTrue(NAV + ".teleport does not face the target it just moved the player next to",
                indexOf(calls, NAV, "faceTarget", FACE_MP_DESC) >= 0);
    }

    @Test
    public void teleportNeverTravelsTheEntityItself() throws Exception {
        for (MethodInsnNode call : calls(method(read(NAV), "teleport", TELEPORT_DESC))) {
            assertFalse("Entity.travelToDimension skips the whole SCM bookkeeping and leaves a half moved player; "
                    + "the helper is called at " + call.owner + "." + call.name, "travelToDimension".equals(call.name));
            assertFalse("Entity.travelToDimension is the wrong path even when it is reached through a subclass",
                    ENTITY.equals(call.owner) && "travelToDimension".equals(call.name));
        }
    }

    @Test
    public void bothHighlightOverloadsAreClientOnly() throws Exception {
        int found = 0;
        for (MethodNode method : read(NAV).methods) {
            if (!"highlight".equals(method.name)) continue;
            found++;
            assertTrue(NAV + ".highlight must be @SideOnly(CLIENT): its body reaches AE2's highlighter, which needs "
                    + "Minecraft.getMinecraft() and RenderWorldLastEvent, and a dedicated server must not carry that "
                    + "reference at all", hasClientSideOnly(method));
        }
        assertEquals("both highlight overloads (five and seven parameters) are expected", 2, found);
    }

    @Test
    public void thePanelDrawsAndTurnsThroughTheHelper() throws Exception {
        ClassNode panel = read(PANEL);
        assertTrue(PANEL + " does not call " + NAV + ".highlight: the locate of the selector and the highlight of the "
                + "row button would draw their own copy again", count(panel, NAV, "highlight") >= 2);
        assertTrue(PANEL + " calls " + NAV + ".highlight but never " + NAV + ".faceTarget: both actions are supposed to "
                + "turn the player toward a target in the dimension he stands in",
                count(panel, NAV, "faceTarget") >= 2);
    }

    @Test
    public void theContainerTeleportsThroughTheHelper() throws Exception {
        ClassNode container = read(CONTAINER);
        assertTrue(CONTAINER + " does not call " + NAV + ".teleport", count(container, NAV, "teleport") >= 1);
        assertTrue(CONTAINER + " does not search the landing spot with " + NAV + ".safeSpot",
                count(container, NAV, "safeSpot") >= 1);
        // The search used to be a private copy here; if it comes back, the two rules drift apart again.
        for (MethodNode method : container.methods) {
            assertFalse(CONTAINER + "." + method.name + " still declares its own safeSpot: the copy in " + NAV
                    + " is the one definition", "safeSpot".equals(method.name));
        }
    }

    private static MethodNode method(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) return method;
        }
        fail(owner.name + " declares no " + name + desc);
        return null;
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode) calls.add((MethodInsnNode) instruction);
        }
        return calls;
    }

    private static int indexOf(List<MethodInsnNode> calls, String owner, String name) {
        for (int i = 0; i < calls.size(); i++) {
            MethodInsnNode call = calls.get(i);
            if (owner.equals(call.owner) && name.equals(call.name)) return i;
        }
        return -1;
    }

    /** Same as {@link #indexOf} but also pins the descriptor, for a name that is overloaded. */
    private static int indexOf(List<MethodInsnNode> calls, String owner, String name, String desc) {
        for (int i = 0; i < calls.size(); i++) {
            MethodInsnNode call = calls.get(i);
            if (owner.equals(call.owner) && name.equals(call.name) && desc.equals(call.desc)) return i;
        }
        return -1;
    }

    private static int count(ClassNode owner, String target, String name) {
        int total = 0;
        for (MethodNode method : owner.methods)
            for (MethodInsnNode call : calls(method))
                if (target.equals(call.owner) && name.equals(call.name)) total++;
        return total;
    }

    /** True when the method carries {@code @SideOnly(Side.CLIENT)}; CLASS retention lands in invisibleAnnotations. */
    private static boolean hasClientSideOnly(MethodNode method) {
        for (List<AnnotationNode> group : annotations(method)) {
            for (AnnotationNode annotation : group) {
                if (!SIDE_ONLY.equals(annotation.desc)) continue;
                if (annotation.values == null) continue;
                for (Object value : annotation.values) {
                    // An enum constant arrives as String[] {descriptor, name}, a plain value as itself.
                    if (value instanceof Object[]) {
                        for (Object element : (Object[]) value) {
                            if (String.valueOf(element).contains("CLIENT")) return true;
                        }
                    } else if (String.valueOf(value).contains("CLIENT")) return true;
                }
            }
        }
        return false;
    }

    private static List<List<AnnotationNode>> annotations(MethodNode method) {
        List<List<AnnotationNode>> groups = new ArrayList<>();
        if (method.invisibleAnnotations != null) groups.add(method.invisibleAnnotations);
        if (method.visibleAnnotations != null) groups.add(method.visibleAnnotations);
        return groups;
    }
}
