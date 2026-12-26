package dev.dogbuddy;

import com.mojang.math.Transformation;
import dev.dogbuddy.mixin.DisplayAccessor;
import dev.dogbuddy.mixin.ItemDisplayAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A client-only puppy. Nothing is sent to the server. */
public class Dog implements ClientModInitializer {
    private static final String[] PARTS = {"body", "head", "ear", "ear", "leg", "leg", "leg", "leg", "tail"};
    private static final float SIZE = 0.9f;
    private final Display.ItemDisplay[] parts = new Display.ItemDisplay[PARTS.length];
    private ClientLevel level;
    private Vec3 pos;
    private float yaw, walk, stride, sit;
    private int age, rollTicks, barkTicks;
    private String pose = "follow";
    private float lie, roll;
    private final Voice voice = new Voice();

    private boolean command(String text) {
        switch (text.toLowerCase().trim()) {
            case "sit" -> pose = "sit";
            case "lay down", "lie down" -> pose = "lay";
            case "come", "stand" -> pose = "follow";
            case "roll over" -> rollTicks = 30;
            case "bark" -> {
                barkTicks = 8;
                if (level != null) level.playLocalSound(pos.x, pos.y, pos.z,
                        SoundEvent.createVariableRangeEvent(ResourceLocation.withDefaultNamespace("entity.wolf.ambient")),
                        SoundSource.NEUTRAL, 1f, 1.4f, false);
            }
            default -> { return false; }
        }
        return true;
    }

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        // "z sit" and friends are caught here and never sent to the server
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            String m = message.toLowerCase().trim();
            return !(m.startsWith("z ") && command(m.substring(2)));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
                literal("dog").then(literal("voice")
                        .then(literal("on").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            voice.start(a -> mc.execute(() -> command(a)), s -> mc.execute(() -> {
                                if (mc.player != null) mc.player.displayClientMessage(
                                        net.minecraft.network.chat.Component.literal("[Dog] " + s), false);
                            }));
                            return 1;
                        }))
                        .then(literal("off").executes(ctx -> { voice.stop(); return 1; })))));
    }

    private void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            level = null;
            return;
        }
        Vec3 owner = mc.player.position();
        if (mc.level != level || parts[0].isRemoved() || pos.distanceTo(owner) > 20) spawn(mc.level, owner);
        age++;

        Vec3 away = owner.subtract(pos).multiply(1, 0, 1);
        double gap = away.length();
        double speed = pose.equals("follow") && rollTicks == 0 && gap > 2.2 ? Math.min(0.4, (gap - 2.2) * 0.25) : 0;
        if (speed > 0) pos = pos.add(away.normalize().scale(speed));
        pos = new Vec3(pos.x, Mth.lerp(0.4, pos.y, ground(pos, owner.y)), pos.z);

        sit = Mth.lerp(0.2f, sit, pose.equals("sit") ? 1 : 0);
        lie = Mth.lerp(0.2f, lie, pose.equals("lay") ? 1 : 0);
        if (rollTicks > 0) rollTicks--;
        if (barkTicks > 0) barkTicks--;
        float progress = rollTicks == 0 ? 0 : 1 - rollTicks / 30f;
        roll = progress * Mth.TWO_PI;
        stride = Mth.lerp(0.3f, stride, (float) Math.min(1, speed * 5));
        walk += 0.3f + (float) speed * 2;
        if (gap > 0.3) yaw = Mth.rotLerp(0.25f, yaw, (float) Math.toDegrees(Math.atan2(away.x, away.z)));

        Quaternionf facing = new Quaternionf().rotationY((float) Math.toRadians(yaw));
        Quaternionf tilt = new Quaternionf().rotationX(-0.45f * sit);
        float bounce = (float) Math.abs(Math.sin(walk)) * 0.6f * stride;
        float swing = (float) Math.sin(walk) * 0.8f * stride;
        Quaternionf headRot = new Quaternionf().rotationZ((float) Math.sin(age * 0.04) * 0.18f * sit)
                .rotateX(barkTicks > 0 ? -0.45f : 0);
        Vector3f headAt = onBody(0, 11, 5, tilt, bounce);

        place(0, onBody(0, 8, 0, tilt, bounce), tilt, facing);
        place(1, headAt, headRot, facing);
        for (int i = 0; i < 2; i++) {
            int side = i == 0 ? 1 : -1;
            Vector3f ear = headRot.transform(new Vector3f(side * 3.9f, 4.6f, 1.2f)).add(headAt);
            float flop = side * (0.2f + Math.abs(swing) * 0.4f);
            place(2 + i, ear, new Quaternionf(headRot).rotateZ(flop), facing);
        }
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? 2.2f : -2.2f;
            boolean front = i < 2;
            float step = (i == 0 || i == 3) ? swing : -swing; // diagonal pairs move together
            Vector3f hip = front ? onBody(x, 5.5f, 3.5f, tilt, bounce) : onBody(x * 1.15f, 5.5f, -4, tilt, bounce);
            if (front) hip.y = 5.5f + bounce;
            hip.y = Mth.lerp(lie, hip.y, 1.4f);
            float bend = Mth.lerp(lie, front ? step : step - 1.45f * sit, -1.5f);
            place(4 + i, hip, new Quaternionf().rotationX(bend), facing);
        }
        Quaternionf wag = new Quaternionf().rotationZ((float) Math.sin(age * 0.9) * 0.55f).rotateX(-0.6f);
        place(8, onBody(0, 9.5f, -6, tilt, bounce), wag, facing);
    }

    // sitting tips the body around the back hips and lowers it
    private Vector3f onBody(float x, float y, float z, Quaternionf tilt, float bounce) {
        Vector3f hip = new Vector3f(0, 5.5f, -4);
        return tilt.transform(new Vector3f(x, y, z).sub(hip)).add(hip).add(0, bounce - 3 * sit - 4.7f * lie, 0);
    }

    private void place(int i, Vector3f joint, Quaternionf rot, Quaternionf facing) {
        // rolling turns the whole dog around the middle of its body
        Quaternionf turn = new Quaternionf().rotationZ(roll);
        Vector3f middle = new Vector3f(0, 8, 0);
        Vector3f moved = turn.transform(new Vector3f(joint).sub(middle)).add(middle)
                .sub(0, 4.5f * (float) Math.sin(roll / 2), 0);
        Vector3f at = facing.transform(moved.mul(SIZE / 16)).add(0, -0.5f, 0);
        Display.ItemDisplay e = parts[i];
        e.setPos(pos.x, pos.y + 0.5, pos.z);
        DisplayAccessor a = (DisplayAccessor) e;
        a.dog$delay(age % 2 == 0 ? 0 : -1);
        a.dog$duration(2);
        a.dog$transform(new Transformation(at, new Quaternionf(facing).mul(turn).mul(rot),
                new Vector3f(SIZE), new Quaternionf()));
    }

    private double ground(Vec3 at, double fallback) {
        BlockPos start = BlockPos.containing(at.x, Math.max(at.y, fallback) + 1, at.z);
        for (int i = 0; i < 8; i++) {
            BlockPos p = start.below(i);
            var shape = level.getBlockState(p).getCollisionShape(level, p);
            if (!shape.isEmpty()) return p.getY() + shape.max(Direction.Axis.Y);
        }
        return fallback;
    }

    private void spawn(ClientLevel newLevel, Vec3 at) {
        if (level == newLevel) for (var e : parts) e.discard();
        level = newLevel;
        pos = at;
        for (int i = 0; i < PARTS.length; i++) {
            var e = new Display.ItemDisplay(EntityType.ITEM_DISPLAY, level);
            e.setId(-888000 - i);
            e.setPos(at.x, at.y + 0.5, at.z);
            e.setOldPosAndRot();
            ItemStack stack = new ItemStack(Items.STICK);
            stack.set(DataComponents.ITEM_MODEL, ResourceLocation.fromNamespaceAndPath("dogbuddy", PARTS[i]));
            ((ItemDisplayAccessor) e).dog$item(stack);
            if (i == 0) ((DisplayAccessor) e).dog$shadow(0.45f);
            level.addEntity(e);
            parts[i] = e;
        }
    }
}
