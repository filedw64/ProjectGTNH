package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.spongepowered.asm.lib.ClassReader;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.lib.Type;
import org.spongepowered.asm.lib.tree.AbstractInsnNode;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.lib.tree.FieldNode;
import org.spongepowered.asm.lib.tree.LdcInsnNode;
import org.spongepowered.asm.lib.tree.MethodInsnNode;
import org.spongepowered.asm.lib.tree.MethodNode;
import org.spongepowered.asm.lib.tree.TypeInsnNode;

import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * The line the machine panel draws has to reach the client: the packet that carries it, the range it is sent over, and
 * what a client does with one it cannot place.
 *
 * <p><b>Why this exists.</b> The render was right and the record was right, and the panel still showed nothing: in a
 * single-player world the client holds its own copy of the tile entity, so the field the server wrote was never the
 * field the client read. The claims pinned below are the fix: one line on the wire with its block coordinates, a
 * broadcast around that block instead of the whole server, a client that drops what it cannot resolve instead of
 * throwing, a 200 character cap on both ends, the one place the line leaves the server, and the fact that nothing here
 * touches NBT or ModularUI.</p>
 */
public class PeBatchLineSyncTest {

    private static final String MESSAGE = "moze_intel.projecte.integration.gt.PeBatchLineMessage";
    private static final String HANDLER = MESSAGE + "$Handler";
    private static final String NETWORK = "moze_intel.projecte.integration.gt.PEGTHatchNetwork";
    private static final String CONTROLLER = "moze_intel.projecte.integration.gt.PeWideController";
    private static final String MIXIN = "moze_intel.projecte.mixins.ae2.PeGtWideControllerMixin";
    private static final String LEDGER = "Lmoze_intel/projecte/integration/gt/PeBatchOutputs;";
    private static final String MESSAGE_INTERNAL = "moze_intel/projecte/integration/gt/PeBatchLineMessage";
    private static final String HANDLER_INTERNAL = MESSAGE_INTERNAL + "$Handler";
    private static final String CONTROLLER_INTERNAL = "moze_intel/projecte/integration/gt/PeWideController";
    private static final String CHANNEL = "cpw/mods/fml/common/network/simpleimpl/SimpleNetworkWrapper";
    private static final String TARGET_POINT = "cpw/mods/fml/common/network/NetworkRegistry$TargetPoint";
    private static final String RESTRICTED = "com.cleanroommc.modularui";
    private static final String ON_MESSAGE = "(" + "L" + MESSAGE_INTERNAL + ";"
            + "Lcpw/mods/fml/common/network/simpleimpl/MessageContext;)"
            + "Lcpw/mods/fml/common/network/simpleimpl/IMessage;";

    // ---------------------------------------------------------------- the line on the wire

    @Test
    public void theLineTravelsWithTheCoordinatesItBelongsTo() throws Exception {
        final String line = "Produced: Magnesium Ingot x 2.15G";
        final ByteBuf buffer = Unpooled.buffer();
        try {
            new PeBatchLineMessage(-20, 146, 50, line).toBytes(buffer);
            final PeBatchLineMessage decoded = new PeBatchLineMessage();
            decoded.fromBytes(buffer);
            assertEquals(-20, decoded.pe$x());
            assertEquals(146, decoded.pe$y());
            assertEquals(50, decoded.pe$z());
            assertEquals("the rendered line crosses the wire verbatim", line, decoded.pe$line());
            assertEquals("and nothing is left behind on the buffer", 0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void theLineIsClippedToTwoHundredCharactersAtBothEndsOfTheWire() throws Exception {
        assertEquals("the cap is 200 characters", 200, PeBatchLineMessage.PE_BATCH_LINE_CHARS);
        final StringBuilder oversize = new StringBuilder();
        for (int i = 0; i < 500; i++) oversize.append('x');
        assertEquals("a published line is clipped before it is sent", 200,
                new PeBatchLineMessage(0, 0, 0, oversize.toString()).pe$line().length());
        assertEquals("a missing line is the empty line, not a null on the wire", "",
                new PeBatchLineMessage(0, 0, 0, null).pe$line());
        final ByteBuf buffer = Unpooled.buffer();
        try {
            buffer.writeInt(0);
            buffer.writeInt(0);
            buffer.writeInt(0);
            // A sender that does not clip (or an older build of this one) must not be able to deliver an oversized line.
            ByteBufUtils.writeUTF8String(buffer, oversize.toString());
            final PeBatchLineMessage decoded = new PeBatchLineMessage();
            decoded.fromBytes(buffer);
            assertEquals("the reader clips too", 200, decoded.pe$line().length());
        } finally {
            buffer.release();
        }
    }

    // ---------------------------------------------------------------- the send

    @Test
    public void theNearbySendIsABoundedTargetPoint() throws Exception {
        final List<AbstractInsnNode> send = code(MESSAGE, "pe$sendNearby", "(Lnet/minecraft/world/World;)V");
        assertTrue("the broadcast is bounded by a TargetPoint around the block",
                hasNewType(send, TARGET_POINT));
        assertTrue("a TargetPoint carries the dimension, or players in another world would receive it",
                indexOfField(send, "net/minecraft/world/World", "provider") >= 0
                        && indexOfField(send, "net/minecraft/world/WorldProvider", "dimensionId") >= 0);
        assertTrue("the point is where the block is, in the middle of its cell",
                hasDoubleConstant(send, 0.5D) && hasDoubleConstant(send, 64.0D));
        assertTrue("the channel broadcasts around that point",
                indexOf(send, Opcodes.INVOKEVIRTUAL, CHANNEL, "sendToAllAround") >= 0);
        for (String forbidden : new String[] { "sendToAll", "sendToServer" }) {
            assertFalse("never " + forbidden + ": that reaches every player on the server",
                    indexOf(send, Opcodes.INVOKEVIRTUAL, CHANNEL, forbidden) >= 0);
        }
    }

    @Test
    public void theLineIsOnlySentWhenThereIsOneAndOnlyFromAServer() throws Exception {
        final List<AbstractInsnNode> send = code(MESSAGE, "pe$sendNearby", "(Lnet/minecraft/world/World;)V");
        final int nullWorld = indexOfEither(send, Opcodes.IFNULL, Opcodes.IFNONNULL);
        final int localSide = indexOfField(send, "net/minecraft/world/World", "isRemote");
        final int emptiness = indexOf(send, Opcodes.INVOKEVIRTUAL, "java/lang/String", "isEmpty");
        final int broadcast = indexOf(send, Opcodes.INVOKEVIRTUAL, CHANNEL, "sendToAllAround");
        assertTrue("a null world is refused", nullWorld >= 0);
        assertTrue("a client must not send this line", localSide > nullWorld);
        assertTrue("an empty line is not a line", emptiness > localSide);
        assertTrue("and only then is anything sent", broadcast > emptiness);
    }

    // ---------------------------------------------------------------- the receiving side

    @Test
    public void theClientDropsWhatItCannotResolveInsteadOfThrowing() throws Exception {
        final List<AbstractInsnNode> body = code(HANDLER, "onMessage", ON_MESSAGE);
        assertEquals("a packet handler never throws at the client", 0, count(body, Opcodes.ATHROW));
        final int world = indexOf(body, Opcodes.INVOKEVIRTUAL, "net/minecraft/world/World", "blockExists");
        final int tile = instanceOf(body, "gregtech/api/interfaces/tileentity/IGregTechTileEntity");
        final int controller = instanceOf(body, CONTROLLER_INTERNAL);
        final int setter = indexOf(body, Opcodes.INVOKEINTERFACE, CONTROLLER_INTERNAL, "pe$setLastBatchLine");
        assertTrue("the block is checked before it is resolved, the way handleUpdateTileEntity does it", world >= 0);
        assertTrue("a non-GregTech tile is dropped", tile >= 0);
        assertTrue("a controller that does not carry this interface is dropped", controller > tile);
        assertTrue("the setter is reachable only behind both guards", setter > controller);
        assertEquals("one write, at one place", 1,
                countCalls(body, CONTROLLER_INTERNAL, "pe$setLastBatchLine"));
    }

    @Test
    public void theSetterThatReceivesItIsOnTheInterfaceTheClientChecks() throws Exception {
        assertNotNull("the client casts to the interface, so the setter has to be declared there",
                method(read(CONTROLLER), "pe$setLastBatchLine", "(Ljava/lang/String;)V"));
        assertNotNull("and the controller mixin is what implements it",
                method(read(MIXIN), "pe$setLastBatchLine", "(Ljava/lang/String;)V"));
    }

    // ---------------------------------------------------------------- the registration

    @Test
    public void thePacketIsRegisteredOnTheModChannel() throws Exception {
        final List<AbstractInsnNode> register = code(NETWORK, "register", "()V");
        // The bounded NEI stocking request follows the stock page request and reply.
        assertEquals("one discriminator per message, 0 through 17", 18,
                countCalls(register, CHANNEL, "registerMessage"));
        assertTrue(hasTypeConstant(register, "moze_intel/projecte/integration/gt/PeStockingDropMessage"));
        assertTrue(hasTypeConstant(register, "moze_intel/projecte/integration/gt/PeStockingDropMessage$Handler"));
        assertTrue("the handler class is the one given to the channel",
                hasTypeConstant(register, HANDLER_INTERNAL));
        assertTrue("the message class is the one given to the channel",
                hasTypeConstant(register, MESSAGE_INTERNAL));
    }

    // ---------------------------------------------------------------- the booking side

    @Test
    public void theBookingPushesTheLineAndLoadingNeverDoes() throws Exception {
        final ClassNode node = read(MIXIN);
        final List<AbstractInsnNode> remember = code(node, "pe$rememberBatch", "(" + LEDGER + ")V");
        assertTrue("the settlement must push what it just booked",
                indexOfCalls(remember, "pe$pushBatch") >= 0);
        final List<AbstractInsnNode> push = code(node, "pe$pushBatch", "()V");
        final int serverSide = indexOfCalls(push, "isServerSide");
        final int built = newTypeIndex(push, MESSAGE_INTERNAL);
        assertTrue("only a server books a batch, and the guard comes first", serverSide >= 0);
        assertTrue("the line is built behind that guard", built > serverSide);
        assertTrue("and the controller's own coordinates travel with it", indexOfCalls(push, "getXCoord") > built);
        assertEquals("the one send", 1, countCalls(push, MESSAGE_INTERNAL, "pe$sendNearby"));
        final List<AbstractInsnNode> load = code(node, "pe$load", "(Lnet/minecraft/nbt/NBTTagCompound;"
                + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V");
        assertEquals("a restored world sends nothing: the client's copy is a session's own", -1,
                newTypeIndex(load, MESSAGE_INTERNAL));
        assertEquals("and never sends either", 0, countCalls(load, MESSAGE_INTERNAL, "pe$sendNearby"));
        final FieldNode line = field(node, "pe$lastBatchInfo");
        assertNotNull("the one field both sides read", line);
        assertTrue("it is written from another thread, so the write has to be visible",
                (line.access & Opcodes.ACC_VOLATILE) != 0);
        assertEquals("the value that arrives by packet is a String", "Ljava/lang/String;", line.desc);
    }

    // ---------------------------------------------------------------- what is not declared

    @Test
    public void nothingOnThisPathDeclaresAModularUiType() throws Exception {
        for (String name : new String[] { MESSAGE, HANDLER, NETWORK, CONTROLLER, MIXIN }) {
            final String pool = new String(bytes(name), StandardCharsets.ISO_8859_1);
            assertFalse(name + " must not name " + RESTRICTED + ": those classes are not on this mod's classpath",
                    pool.contains(RESTRICTED) || pool.contains("cleanroommc/modularui"));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static ClassLoader loader() {
        return PeBatchLineSyncTest.class.getClassLoader();
    }

    private static byte[] bytes(String name) throws Exception {
        final InputStream in = loader().getResourceAsStream(name.replace('.', '/') + ".class");
        assertNotNull(name + " must exist as a compiled class", in);
        if (in == null) return new byte[0];
        try {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) > 0) out.write(chunk, 0, read);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static ClassNode read(String name) throws Exception {
        final ClassNode node = new ClassNode();
        new ClassReader(bytes(name)).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && (desc == null || desc.equals(method.desc))) return method;
        }
        return null;
    }

    private static FieldNode field(ClassNode node, String name) {
        for (FieldNode field : node.fields) {
            if (name.equals(field.name)) return field;
        }
        return null;
    }

    private static List<AbstractInsnNode> code(String className, String name, String desc) throws Exception {
        final ClassNode node = read(className);
        final MethodNode method = method(node, name, desc);
        assertNotNull(className + "." + name + desc + " must exist", method);
        final List<AbstractInsnNode> answer = new ArrayList<>();
        if (method == null) return answer;
        for (AbstractInsnNode insn : method.instructions.toArray()) answer.add(insn);
        return answer;
    }

    private static List<AbstractInsnNode> code(ClassNode node, String name, String desc) {
        final MethodNode method = method(node, name, desc);
        assertNotNull(name + desc + " must exist", method);
        final List<AbstractInsnNode> answer = new ArrayList<>();
        if (method == null) return answer;
        for (AbstractInsnNode insn : method.instructions.toArray()) answer.add(insn);
        return answer;
    }

    /** Where the first instruction with {@code opcode}, {@code owner} and {@code name} sits, or -1. */
    private static int indexOf(List<AbstractInsnNode> code, int opcode, String owner, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn.getOpcode() != opcode || !(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (name.equals(call.name) && (owner == null || owner.equals(call.owner))) return i;
        }
        return -1;
    }

    /** Where the first read or write of the field {@code owner.name} sits, or -1. */
    private static int indexOfField(List<AbstractInsnNode> code, String owner, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (!(insn instanceof org.spongepowered.asm.lib.tree.FieldInsnNode)) continue;
            final org.spongepowered.asm.lib.tree.FieldInsnNode field =
                    (org.spongepowered.asm.lib.tree.FieldInsnNode) insn;
            if (name.equals(field.name) && (owner == null || owner.equals(field.owner))) return i;
        }
        return -1;
    }

    /** Where the first call of {@code name}, whatever it is called on and whatever opcode javac chose, sits. */
    private static int indexOfCalls(List<AbstractInsnNode> code, String name) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn instanceof MethodInsnNode && name.equals(((MethodInsnNode) insn).name)) return i;
        }
        return -1;
    }

    private static int countCalls(List<AbstractInsnNode> code, String owner, String name) {
        int found = 0;
        for (AbstractInsnNode insn : code) {
            if (!(insn instanceof MethodInsnNode)) continue;
            final MethodInsnNode call = (MethodInsnNode) insn;
            if (name.equals(call.name) && (owner == null || owner.equals(call.owner))) found++;
        }
        return found;
    }

    private static int count(List<AbstractInsnNode> code, int opcode) {
        int found = 0;
        for (AbstractInsnNode insn : code) {
            if (insn.getOpcode() == opcode) found++;
        }
        return found;
    }

    private static int indexOfEither(List<AbstractInsnNode> code, int first, int second) {
        for (int i = 0; i < code.size(); i++) {
            final int opcode = code.get(i).getOpcode();
            if (opcode == first || opcode == second) return i;
        }
        return -1;
    }

    /** Where the first {@code instanceof} of {@code internalName} sits, or -1. */
    private static int instanceOf(List<AbstractInsnNode> code, String internalName) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn.getOpcode() == Opcodes.INSTANCEOF && internalName.equals(((TypeInsnNode) insn).desc)) return i;
        }
        return -1;
    }

    private static int newTypeIndex(List<AbstractInsnNode> code, String internalName) {
        for (int i = 0; i < code.size(); i++) {
            final AbstractInsnNode insn = code.get(i);
            if (insn.getOpcode() == Opcodes.NEW && internalName.equals(((TypeInsnNode) insn).desc)) return i;
        }
        return -1;
    }

    private static boolean hasNewType(List<AbstractInsnNode> code, String internalName) {
        return newTypeIndex(code, internalName) >= 0;
    }

    private static boolean hasDoubleConstant(List<AbstractInsnNode> code, double value) {
        for (AbstractInsnNode insn : code) {
            if (insn instanceof LdcInsnNode && Double.valueOf(value).equals(((LdcInsnNode) insn).cst)) return true;
        }
        return false;
    }

    /** Whether the body loads {@code internalName} as a class constant ({@code .class}). */
    private static boolean hasTypeConstant(List<AbstractInsnNode> code, String internalName) {
        for (AbstractInsnNode insn : code) {
            if (!(insn instanceof LdcInsnNode)) continue;
            final Object constant = ((LdcInsnNode) insn).cst;
            if (constant instanceof Type && internalName.equals(((Type) constant).getInternalName())) return true;
        }
        return false;
    }
}
