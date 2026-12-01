package com.probot;

import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class CombatBot {
    private static int pearlCooldown = 0;
    private static int actionDelay = 0;

    private CombatBot() {}

    public static void stopMoving() {
        Minecraft client = Minecraft.getInstance();
        if (client.options == null) return;
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keySprint.setDown(false);
    }

    public static void tick(Minecraft client) {
        if (client.player == null || client.level == null || client.gameMode == null) {
            return;
        }

        if (pearlCooldown > 0) pearlCooldown--;
        if (actionDelay > 0) actionDelay--;

        CombatMode.Mode mode = CombatMode.get();
        if (mode == CombatMode.Mode.OFF) {
            return;
        }

        LivingEntity target = findTarget(client);
        if (target == null) {
            stopMoving();
            return;
        }

        if (mode == CombatMode.Mode.SWORD) {
            tickSword(client, target);
        } else if (mode == CombatMode.Mode.CRYSTAL) {
            tickCrystal(client, target);
        }
    }

    private static LivingEntity findTarget(Minecraft client) {
        LocalPlayer player = client.player;
        AABB box = player.getBoundingBox().inflate(32.0);

        List<LivingEntity> entities = client.level.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> e != player && e.isAlive() && !e.isSpectator() && isValidType(e)
        );

        if (entities.isEmpty()) {
            return null;
        }

        if (TargetSettings.nearestOnly) {
            entities.sort(Comparator.comparingDouble(player::distanceToSqr));
        }

        return entities.get(0);
    }

    private static boolean isValidType(LivingEntity entity) {
        if (entity instanceof Player) {
            return TargetSettings.players;
        }
        if (entity instanceof Mob) {
            return TargetSettings.mobs;
        }
        return false;
    }

    private static void tickSword(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;

        equipBestSword(client);
        lookAtEntity(player, target);
        moveToward(client, target, 2.5);

        if (player.distanceTo(target) <= 3.6 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private static void tickCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        if (TargetSettings.autoPearl && dist > 8.0 && pearlCooldown == 0 && selectItem(client, Items.ENDER_PEARL)) {
            lookAtPos(player, target.position().add(0, 1.5, 0));
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            pearlCooldown = 40;
            return;
        }

        moveToward(client, target, 3.5);

        EndCrystal crystal = findNearbyCrystal(client, target);
        if (crystal != null) {
            lookAtEntity(player, crystal);
            client.gameMode.attack(player, crystal);
            player.swing(InteractionHand.MAIN_HAND);
            return;
        }

        if (actionDelay > 0) {
            return;
        }

        if (hasItemInHotbar(player, Items.END_CRYSTAL)) {
            BlockPos basePos = findCrystalBase(client, target);
            if (basePos != null) {
                if (selectItem(client, Items.END_CRYSTAL)) {
                    placeOnTop(client, basePos);
                    actionDelay = 1;
                    return;
                }
            } else if (TargetSettings.autoObsidian && selectItem(client, Items.OBSIDIAN)) {
                BlockPos obbySpot = findSpotForObsidian(client, target);
                if (obbySpot != null) {
                    placeOnTop(client, obbySpot.below());
                    actionDelay = 2;
                    return;
                }
            }
        }

        if (TargetSettings.autoAnchor
                && hasItemInHotbar(player, Items.RESPAWN_ANCHOR)
                && hasItemInHotbar(player, Items.GLOWSTONE)) {
            BlockPos anchorPos = findNearbyAnchor(client, target);
            if (anchorPos != null) {
                BlockState state = client.level.getBlockState(anchorPos);
                int charges = state.getValue(RespawnAnchorBlock.CHARGE);
                if (charges == 0) {
                    if (selectItem(client, Items.GLOWSTONE)) {
                        placeOnTop(client, anchorPos);
                        actionDelay = 2;
                        return;
                    }
                } else {
                    equipBestSword(client);
                    placeOnTop(client, anchorPos);
                    actionDelay = 2;
                    return;
                }
            } else if (selectItem(client, Items.RESPAWN_ANCHOR)) {
                BlockPos spot = findSpotForObsidian(client, target);
                if (spot != null) {
                    placeOnTop(client, spot.below());
                    actionDelay = 2;
                    return;
                }
            }
        }

        tickSword(client, target);
    }

    private static EndCrystal findNearbyCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        AABB search = target.getBoundingBox().inflate(4.5);
        List<EndCrystal> crystals = client.level.getEntitiesOfClass(EndCrystal.class, search);

        for (EndCrystal crystal : crystals) {
            if (player.distanceTo(crystal) <= 4.5) {
                return crystal;
            }
        }
        return null;
    }

    private static BlockPos findCrystalBase(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = targetPos.offset(dx, dy, dz);
                    if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 20.0) continue;

                    BlockState state = client.level.getBlockState(pos);
                    if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;

                    BlockPos above = pos.above();
                    if (!client.level.getBlockState(above).isAir()) continue;

                    AABB crystalBox = new AABB(above).expandTowards(0, 1, 0);
                    if (!client.level.getEntities(null, crystalBox).isEmpty()) continue;

                    double d = target.distanceToSqr(Vec3.atCenterOf(above));
                    if (d < bestDist) {
                        bestDist = d;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos findSpotForObsidian(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos pos = targetPos.relative(dir);
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 18.0) continue;

            if (client.level.getBlockState(pos).isAir()
                    && client.level.getBlockState(pos.above()).isAir()
                    && !client.level.getBlockState(pos.below()).isAir()) {
                AABB box = new AABB(pos);
                if (client.level.getEntities(null, box).isEmpty()) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static BlockPos findNearbyAnchor(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = targetPos.offset(dx, dy, dz);
                    if (player.distanceToSqr(Vec3.atCenterOf(pos)) <= 20.0
                            && client.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static void placeOnTop(Minecraft client, BlockPos basePos) {
        LocalPlayer player = client.player;
        Vec3 hitVec = Vec3.atCenterOf(basePos).add(0, 0.5, 0);
        lookAtPos(player, hitVec);

        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, basePos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }

    private static void moveToward(Minecraft client, LivingEntity target, double stopDistance) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        if (dist > stopDistance) {
            client.options.keyUp.setDown(true);
            client.options.keySprint.setDown(true);
            client.options.keyJump.setDown(player.horizontalCollision && player.onGround());
        } else {
            client.options.keyUp.setDown(false);
            client.options.keySprint.setDown(false);
            client.options.keyJump.setDown(false);
        }
    }

    private static void lookAtEntity(LocalPlayer player, Entity target) {
        lookAtPos(player, new Vec3(target.getX(), target.getEyeY() - 0.2, target.getZ()));
    }

    private static void lookAtPos(LocalPlayer player, Vec3 targetPos) {
        Vec3 eye = player.getEyePosition();
        double dx = targetPos.x - eye.x;
        double dy = targetPos.y - eye.y;
        double dz = targetPos.z - eye.z;
        double flatDist = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, flatDist)));

        player.setYRot(yaw);
        player.setXRot(pitch);
    }

    private static boolean hasItemInHotbar(LocalPlayer player, Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                return true;
            }
        }
        return false;
    }

    private static boolean selectItem(Minecraft client, Item item) {
        LocalPlayer player = client.player;
        if (player.getMainHandItem().is(item)) {
            return true;
        }

        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                player.getInventory().setSelectedSlot(i);
                player.connection.send(new ServerboundSetCarriedItemPacket(i));
                return true;
            }
        }
        return false;
    }

    private static void equipBestSword(Minecraft client) {
        Item[] swords = {
            Items.NETHERITE_SWORD,
            Items.DIAMOND_SWORD,
            Items.IRON_SWORD,
            Items.STONE_SWORD,
            Items.GOLDEN_SWORD,
            Items.WOODEN_SWORD
        };

        for (Item sword : swords) {
            if (selectItem(client, sword)) {
                return;
            }
        }
    }
                        }
