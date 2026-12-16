package com.tom.ccgamepads.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tom.ccgamepads.GamepadBinding;
import com.tom.ccgamepads.GamepadRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

@OnlyIn(Dist.CLIENT)
public final class GamepadCableRenderer {
    private static final int CABLE_SEGMENTS = 18;
    private static final float CABLE_WIDTH = 0.035F;
    private static final double CABLE_SNAP_DISTANCE = 16.0;
    private static final double CABLE_REATTACH_DISTANCE = 12.0;
    private static final Map<String, Boolean> CABLE_ATTACHED = new HashMap<>();

    private GamepadCableRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (!GamepadClientConfig.wireCables()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        MultiBufferSource.BufferSource buffer = MultiBufferSource.immediate(new ByteBufferBuilder(1024));
        VertexConsumer consumer = buffer.getBuffer(RenderType.debugQuads());
        PoseStack poseStack = event.getPoseStack();
        Camera camera = event.getCamera();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);

        poseStack.pushPose();
        poseStack.translate(-camera.getPosition().x, -camera.getPosition().y, -camera.getPosition().z);
        for (Player player : mc.level.players()) {
            renderCableForHand(player, InteractionHand.MAIN_HAND, partialTick, camera, poseStack, consumer);
            renderCableForHand(player, InteractionHand.OFF_HAND, partialTick, camera, poseStack, consumer);
        }
        poseStack.popPose();
        buffer.endBatch(RenderType.debugQuads());
    }

    private static void renderCableForHand(Player player, InteractionHand hand, float partialTick, Camera camera,
                                           PoseStack poseStack, VertexConsumer consumer) {
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.is(GamepadRegistry.GAMEPAD_ITEM.get())) return;

        GamepadBinding binding = GamepadBinding.get(stack);
        if (binding == null || !binding.dimension().equals(player.level().dimension())) return;

        Vec3 start = handPosition(player, hand, partialTick, camera);
        BlockPos pos = binding.pos();
        Vec3 end = new Vec3(pos.getX() + 0.5, pos.getY() + 0.55, pos.getZ() + 0.5);
        if (!cableAttached(player, hand, start.distanceTo(end))) return;
        looseCable(poseStack, consumer, start, end, camera.getPosition(), CABLE_WIDTH, 16, 16, 18);
    }

    private static boolean cableAttached(Player player, InteractionHand hand, double length) {
        String key = player.getUUID() + ":" + hand.name();
        boolean attached = CABLE_ATTACHED.getOrDefault(key, true);
        if (attached && length > CABLE_SNAP_DISTANCE) {
            attached = false;
        } else if (!attached && length < CABLE_REATTACH_DISTANCE) {
            attached = true;
        }
        CABLE_ATTACHED.put(key, attached);
        return attached;
    }

    private static Vec3 handPosition(Player player, InteractionHand hand, float partialTick, Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player && mc.options.getCameraType().isFirstPerson()) {
            return controllerPosition(player, hand, partialTick, camera);
        }

        Vec3 base = player.getPosition(partialTick).add(0.0, player.isCrouching() ? 1.05 : 1.25, 0.0);
        Vec3 look = player.getViewVector(partialTick);
        Vec3 side = new Vec3(-look.z, 0.0, look.x).normalize();
        double direction = hand == InteractionHand.MAIN_HAND && player.getMainArm() == HumanoidArm.LEFT ? -1.0 : 1.0;
        if (hand == InteractionHand.OFF_HAND) direction = -direction;
        return base.add(side.scale(0.32 * direction)).add(look.scale(0.22));
    }

    private static Vec3 controllerPosition(Player player, InteractionHand hand, float partialTick, Camera camera) {
        PoseStack poseStack = new PoseStack();
        if (GamepadClientConfig.render3dGamepad()) {
            GamepadItemRenderer.applyFirstPersonPose(poseStack, hand, player.getViewXRot(partialTick), 0.0F,
                    player.getAttackAnim(partialTick), null);
        } else {
            HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
            int side = arm == HumanoidArm.RIGHT ? 1 : -1;
            poseStack.translate(side * 0.56F, -0.52F, -0.72F);
            float swing = player.getAttackAnim(partialTick);
            float swingSqrt = Mth.sin(Mth.sqrt(swing) * (float)Math.PI);
            poseStack.mulPose(Axis.YP.rotationDegrees(side * (45.0F + Mth.sin(swing * swing * (float)Math.PI) * -20.0F)));
            poseStack.mulPose(Axis.ZP.rotationDegrees(side * swingSqrt * -20.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(swingSqrt * -80.0F));
            poseStack.mulPose(Axis.YP.rotationDegrees(side * -45.0F));
        }

        Matrix4f matrix = poseStack.last().pose();
        Vector3f local = new Vector3f(matrix.m30(), matrix.m31(), matrix.m32());
        Vector3f look = camera.getLookVector();
        Vector3f up = camera.getUpVector();
        Vector3f left = camera.getLeftVector();

        Vec3 forward = new Vec3(look.x(), look.y(), look.z());
        Vec3 upVec = new Vec3(up.x(), up.y(), up.z());
        Vec3 right = new Vec3(-left.x(), -left.y(), -left.z());

        return camera.getPosition()
                .add(right.scale(local.x()))
                .add(upVec.scale(local.y()))
                .add(forward.scale(-local.z()));
    }

    private static void looseCable(PoseStack poseStack, VertexConsumer consumer, Vec3 start, Vec3 end, Vec3 camera, float width,
                                   int red, int green, int blue) {
        double distance = start.distanceTo(end);
        if (distance < 0.01) return;

        double sag = Mth.clamp(distance * 0.075, 0.08, 0.85);
        Vec3 previous = start;
        for (int i = 1; i <= CABLE_SEGMENTS; i++) {
            float t = (float)i / CABLE_SEGMENTS;
            Vec3 point = start.lerp(end, t).add(0.0, -Math.sin(t * Math.PI) * sag, 0.0);
            cableSegment(poseStack, consumer, previous, point, camera, width, red, green, blue);
            previous = point;
        }
    }

    private static void cableSegment(PoseStack poseStack, VertexConsumer consumer, Vec3 start, Vec3 end, Vec3 camera,
                                     float width, int red, int green, int blue) {
        Vec3 direction = end.subtract(start);
        if (direction.lengthSqr() < 0.0001) return;
        Vec3 side = direction.cross(camera.subtract(start)).normalize();
        if (side.lengthSqr() < 0.0001) side = new Vec3(0.0, 1.0, 0.0);
        side = side.scale(width);
        Vec3 a = start.add(side);
        Vec3 b = start.subtract(side);
        Vec3 c = end.subtract(side);
        Vec3 d = end.add(side);
        Matrix4f matrix = poseStack.last().pose();
        consumer.addVertex(matrix, (float)a.x, (float)a.y, (float)a.z).setColor(red, green, blue, 255);
        consumer.addVertex(matrix, (float)b.x, (float)b.y, (float)b.z).setColor(red, green, blue, 255);
        consumer.addVertex(matrix, (float)c.x, (float)c.y, (float)c.z).setColor(red, green, blue, 255);
        consumer.addVertex(matrix, (float)d.x, (float)d.y, (float)d.z).setColor(red, green, blue, 255);
    }
}
