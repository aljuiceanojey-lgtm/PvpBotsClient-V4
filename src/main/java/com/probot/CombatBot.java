package com.probot;

import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
    private static int windChargeCooldown = 0;
    private static int lungeCooldown = 0;
    private static int fireworkCooldown = 0;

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
        if (windChargeCooldown > 0) windChargeCooldown--;
        if (lungeCooldown > 0) lungeCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;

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
        } else if (mode == CombatMode.Mode.MACE) {
            tickMace(client, target);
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

        // 1. Auto Pearl when far
        if (TargetSettings.autoPearl && dist > 8.0 && pearlCooldown == 0 && selectItem(client, Items.ENDER_PEARL)) {
            lookAtPos(player, target.position().add(0, 1.5, 0));
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            pearlCooldown = 40;
            return;
        }

        moveToward(client, target, 2.2);

        // 2. Immediately explode any End Crystal near the target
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

        boolean stuckToEnemy = dist <= 2.6 || player.horizontalCollision;

        // 3. If stuck/close to enemy, prioritize Respawn Anchor right away!
        if (stuckToEnemy && TargetSettings.autoAnchor && tryUseAnchor(client, target)) {
            return;
        }

        // 4. Place End Crystal on nearby Obsidian/Bedrock, or place Obsidian first
        if (hasItemInHotbar(player, Items.END_CRYSTAL)) {
            BlockPos basePos = findCrystalBase(client, target);
            if (basePos != null) {
                if (selectItem(client, Items.END_CRYSTAL)) {
                    placeOnTop(client, basePos);
                    actionDelay = 1;
                    return;
                }
            } else if (TargetSettings.autoObsidian && selectItem(client, Items.OBSIDIAN)) {
                BlockPos obbySpot = findSpotForBlock(client, target);
                if (obbySpot != null) {
                    placeBlockAt(client, obbySpot);
                    actionDelay = 2;
                    return;
                }
            }
        }

        // 5. Try Anchor even if not stuck when crystals couldn't be placed
        if (TargetSettings.autoAnchor && tryUseAnchor(client, target)) {
            return;
        }

        // 6. Fallback to sword attack if close
        tickSword(client, target);
    }

    private static boolean tryUseAnchor(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        if (!hasItemInHotbar(player, Items.RESPAWN_ANCHOR) || !hasItemInHotbar(player, Items.GLOWSTONE)) {
            return false;
        }

        BlockPos anchorPos = findNearbyAnchor(client, target);
        if (anchorPos != null) {
            BlockState state = client.level.getBlockState(anchorPos);
            int charges = state.getValue(RespawnAnchorBlock.CHARGE);
            if (charges == 0) {
                if (selectItem(client, Items.GLOWSTONE)) {
                    placeOnTop(client, anchorPos);
                    actionDelay = 1;
                    return true;
                }
            } else {
                // Swap off glowstone (to sword or anchor) and right-click to detonate
                if (!equipBestSword(client)) {
                    selectItem(client, Items.RESPAWN_ANCHOR);
                }
                placeOnTop(client, anchorPos);
                actionDelay = 2;
                return true;
            }
        } else if (selectItem(client, Items.RESPAWN_ANCHOR)) {
            BlockPos spot = findAnchorPlacementSpot(client, target);
            if (spot != null) {
                placeBlockAt(client, spot);
                actionDelay = 1;
                return true;
            }
        }
        return false;
    }

    private static void tickMace(Minecraft client, LivingEntity target) {
        switch (TargetSettings.maceMode) {
            case WIND_MACE_SPEAR -> tickWindMaceSpear(client, target);
            case ELYTRA_MACE -> tickElytraMace(client, target);
            case WEMMBU -> tickWemmbuMode(client, target);
        }
    }

    private static void tickWindMaceSpear(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);
        boolean falling = !player.onGround() && player.getDeltaMovement().y < -0.08;

        moveToward(client, target, 1.8);

        // 1. Mid-air Mace Swap Smash right before hitting target
        if (falling && dist <= 4.3 && selectItem(client, Items.MACE)) {
            lookAtEntity(player, target);
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            equipSpearOrSword(client);
            return;
        }

        // 2. Spear Lunge when approaching target
        if (dist > 3.2 && dist <= 7.5 && lungeCooldown == 0 && equipSpearOrTrident(client)) {
            lookAtEntity(player, target);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            Vec3 dir = target.position().subtract(player.position()).normalize();
            player.setDeltaMovement(dir.x * 0.95, Math.max(player.getDeltaMovement().y, 0.35), dir.z * 0.95);
            lungeCooldown = 25;
            return;
        }

        // 3. Wind Charge Launch when on ground near enemy
        if (player.onGround() && dist <= 5.5 && windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
            player.setXRot(90.0F);
            client.options.keyJump.setDown(true);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            windChargeCooldown = 18;
            return;
        }

        // 4. Legit weapon hold & melee while waiting
        equipSpearOrSword(client);
        lookAtEntity(player, target);
        if (dist <= 3.6 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private static void tickElytraMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        lookAtEntity(player, target);
        moveToward(client, target, 1.5);

        // 1. Smash with Mace when within reach
        if (!player.onGround() && dist <= 4.5 && selectItem(client, Items.MACE)) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            return;
        }

        // 2. If gliding with Elytra and far/low, boost with Firework Rocket
        if (player.isFallFlying() && dist > 6.0 && fireworkCooldown == 0 && selectItem(client, Items.FIREWORK_ROCKET)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            fireworkCooldown = 25;
            return;
        }

        // 3. Launch into air with Wind Charge if on ground
        if (player.onGround() && dist <= 10.0 && windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
            player.setXRot(90.0F);
            client.options.keyJump.setDown(true);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            windChargeCooldown = 20;
            return;
        }

        // Ready the Mace while diving
        if (!player.onGround()) {
            selectItem(client, Items.MACE);
        }
    }

    private static void tickWemmbuMode(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);
        boolean falling = !player.onGround() && player.getDeltaMovement().y < -0.05;

        moveToward(client, target, 1.5);

        // 1. Wemmbu last-tick Mace swap slam while falling
        if (falling && dist <= 4.5 && selectItem(client, Items.MACE)) {
            lookAtEntity(player, target);
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            equipBestSword(client);
            return;
        }

        // 2. Continuous Wind Charge pogo jump when on ground
        if (player.onGround() && dist <= 6.5 && windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
            player.setXRot(90.0F);
            client.options.keyJump.setDown(true);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            windChargeCooldown = 12;
            return;
        }

        // 3. Track enemy in air holding Sword until impact moment
        equipBestSword(client);
        lookAtEntity(player, target);
        if (player.onGround() && dist <= 3.5 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
        }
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

    private static BlockPos findSpotForBlock(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos pos = targetPos.relative(dir);
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 18.0) continue;

            if (client.level.getBlockState(pos).isAir()
                    && client.level.getBlockState(pos.above()).isAir()
                    && hasAdjacentSolidBlock(client, pos)) {
                AABB box = new AABB(pos);
                if (client.level.getEntities(null, box).isEmpty()) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static BlockPos findAnchorPlacementSpot(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();

        // Check right above target's head first (classic hole anchor trap), then sides
        BlockPos[] candidates = {
            targetPos.above(2),
            targetPos.north(),
            targetPos.south(),
            targetPos.east(),
            targetPos.west(),
            targetPos.north().above(),
            targetPos.south().above(),
            targetPos.east().above(),
            targetPos.west().above()
        };

        for (BlockPos pos : candidates) {
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 20.0) continue;
            if (!client.level.getBlockState(pos).isAir()) continue;
            if (!hasAdjacentSolidBlock(client, pos)) continue;

            AABB box = new AABB(pos);
            if (client.level.getEntities(null, box).isEmpty()) {
                return pos;
            }
        }
        return null;
    }

    private static boolean hasAdjacentSolidBlock(Minecraft client, BlockPos pos) {
        for (Direction dir : Direction.values()) {
            if (!client.level.getBlockState(pos.relative(dir)).isAir()) {
                return true;
            }
        }
        return false;
    }

    private static void placeBlockAt(Minecraft client, BlockPos targetAirPos) {
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = targetAirPos.relative(dir);
            if (!client.level.getBlockState(neighbor).isAir()) {
                Direction clickFace = dir.getOpposite();
                Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                        clickFace.getStepX() * 0.5,
                        clickFace.getStepY() * 0.5,
                        clickFace.getStepZ() * 0.5
                );
                lookAtPos(client.player, hitVec);
                BlockHitResult hit = new BlockHitResult(hitVec, clickFace, neighbor, false);
                client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
                client.player.swing(InteractionHand.MAIN_HAND);
                return;
            }
        }
    }

    private static BlockPos findNearbyAnchor(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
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

    private static boolean equipSpearOrTrident(Minecraft client) {
        LocalPlayer player = client.player;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (id.contains("spear") || stack.is(Items.TRIDENT)) {
                player.getInventory().setSelectedSlot(i);
                player.connection.send(new ServerboundSetCarriedItemPacket(i));
                return true;
            }
        }
        return false;
    }

    private static void equipSpearOrSword(Minecraft client) {
        if (!equipSpearOrTrident(client)) {
            equipBestSword(client);
        }
    }

    private static boolean equipBestSword(Minecraft client) {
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
                return true;
            }
        }
        return false;
    }
}
