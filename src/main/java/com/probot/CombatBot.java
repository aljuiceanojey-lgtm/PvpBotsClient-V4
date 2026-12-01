package com.probot;

import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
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

    // Dodge strafe state
    private static int strafeTimer = 0;
    private static int strafeDir = 1;

    // 2-Second (40 ticks) Auto Totem timer
    private static int totemMissingTicks = 0;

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

        // Always run Auto Totem (2-second delay)
        tickAutoTotem(client);

        CombatMode.Mode mode = CombatMode.get();
        if (mode == CombatMode.Mode.OFF) {
            return;
        }

        LivingEntity target = findTarget(client, mode);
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

    private static void tickAutoTotem(Minecraft client) {
        if (!TargetSettings.autoTotem) {
            totemMissingTicks = 0;
            return;
        }

        LocalPlayer player = client.player;
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            totemMissingTicks = 0;
            return;
        }

        totemMissingTicks++;
        // Wait 2 seconds (40 ticks) before swapping totem into offhand
        if (totemMissingTicks < 40) {
            return;
        }

        int totemSlot = findInventorySlot(player, Items.TOTEM_OF_UNDYING);
        if (totemSlot != -1) {
            int containerSlot = totemSlot < 9 ? totemSlot + 36 : totemSlot;
            client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId,
                    containerSlot,
                    40,
                    ClickType.SWAP,
                    player
            );
            totemMissingTicks = 0;
        }
    }

    private static int findInventorySlot(LocalPlayer player, Item item) {
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    private static LivingEntity findTarget(Minecraft client, CombatMode.Mode mode) {
        LocalPlayer player = client.player;
        AABB box = player.getBoundingBox().inflate(32.0);

        List<LivingEntity> entities = client.level.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> e != player && e.isAlive() && !e.isSpectator() && isValidType(e, mode)
        );

        if (entities.isEmpty()) {
            return null;
        }

        entities.sort(Comparator.comparingDouble(player::distanceToSqr));
        return entities.get(0);
    }

    private static boolean isValidType(LivingEntity entity, CombatMode.Mode mode) {
        if (mode == CombatMode.Mode.MACE) {
            if (entity instanceof Player) return TargetSettings.macePlayersOnly;
            if (entity instanceof Mob) return TargetSettings.maceMobsOnly;
            return false;
        }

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
        double dist = player.distanceTo(target);

        equipBestSword(client);
        faceCharacterOnly(player, target);

        // Dodge enemy by strafing left/right and jumping for high critical damage
        moveAndDodge(client, target, 2.3, true, true);

        if (dist <= 3.8) {
            boolean isCritFalling = !player.onGround() && player.fallDistance > 0.05F;
            float cooldown = player.getAttackStrengthScale(0.0F);

            // Swing on falling crit for maximum damage, or when weapon cooldown is ready
            if ((isCritFalling && cooldown >= 0.75F) || cooldown >= 0.92F) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    private static void tickCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        // 1. Auto Pearl when far
        if (TargetSettings.autoPearl && dist > 8.0 && pearlCooldown == 0 && selectItem(client, Items.ENDER_PEARL)) {
            faceCharacterOnly(player, target);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            pearlCooldown = 40;
            return;
        }

        moveAndDodge(client, target, 2.2, true, false);

        // 2. Immediately explode any End Crystal near the target
        EndCrystal crystal = findNearbyCrystal(client, target);
        if (crystal != null) {
            faceCharacterOnly(player, crystal);
            client.gameMode.attack(player, crystal);
            player.swing(InteractionHand.MAIN_HAND);
            return;
        }

        if (actionDelay > 0) {
            return;
        }

        boolean stuckToEnemy = dist <= 2.6 || player.horizontalCollision;

        // 3. When stuck/close to enemy, prioritize Respawn Anchor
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

        // 5. Fallback Anchor check
        if (TargetSettings.autoAnchor && tryUseAnchor(client, target)) {
            return;
        }

        // 6. Fallback to CPVP sword attack if close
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
        LocalPlayer player = client.player;
        boolean hasElytra = player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) || player.isFallFlying();

        if (hasElytra) {
            // Wearing Elytra -> Elytra + Spear + Mace
            tickElytraSpearMace(client, target);
        } else {
            // No Elytra -> Wind Charge + Spear + Mace
            tickWindSpearMace(client, target);
        }
    }

    private static void tickElytraSpearMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);
        boolean airborne = !player.onGround();

        faceCharacterOnly(player, target);
        moveAndDodge(client, target, 1.5, true, true);

        // 1. Mid-air Mace Swap Smash when in range
        if (airborne && dist <= 4.5 && selectItem(client, Items.MACE)) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            equipSpearOrSword(client);
            return;
        }

        // 2. Spear lunge toward enemy
        if (dist > 3.0 && dist <= 8.0 && lungeCooldown == 0 && equipSpearOrTrident(client)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            Vec3 dir = target.position().subtract(player.position()).normalize();
            player.setDeltaMovement(dir.x * 0.95, Math.max(player.getDeltaMovement().y, 0.4), dir.z * 0.95);
            lungeCooldown = 22;
            return;
        }

        // 3. Firework boost if gliding with Elytra
        if (player.isFallFlying() && dist > 5.5 && fireworkCooldown == 0 && selectItem(client, Items.FIREWORK_ROCKET)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            fireworkCooldown = 25;
            return;
        }

        // 4. Melee attack with Spear/Sword
        equipSpearOrSword(client);
        if (dist <= 3.7 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private static void tickWindSpearMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);
        boolean falling = !player.onGround() && player.getDeltaMovement().y < -0.05;

        faceCharacterOnly(player, target);
        moveAndDodge(client, target, 1.8, true, true);

        // 1. Mid-air Mace Swap Smash right before landing on target
        if (falling && dist <= 4.4 && selectItem(client, Items.MACE)) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            equipSpearOrSword(client);
            return;
        }

        // 2. Spear Lunge when closing gap
        if (dist > 3.0 && dist <= 7.5 && lungeCooldown == 0 && equipSpearOrTrident(client)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            Vec3 dir = target.position().subtract(player.position()).normalize();
            player.setDeltaMovement(dir.x * 0.95, Math.max(player.getDeltaMovement().y, 0.38), dir.z * 0.95);
            lungeCooldown = 22;
            return;
        }

        // 3. Wind Charge launch when on ground near enemy
        if (player.onGround() && dist <= 5.5 && windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
            client.options.keyJump.setDown(true);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            player.setDeltaMovement(player.getDeltaMovement().x, 0.85, player.getDeltaMovement().z);
            windChargeCooldown = 18;
            return;
        }

        // 4. Hold Spear/Sword and attack in melee
        equipSpearOrSword(client);
        if (dist <= 3.7 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
        }
    }

    /**
     * Rotates ONLY the character body/head visually without touching the player's camera/screen.
     */
    private static void faceCharacterOnly(LocalPlayer player, Entity target) {
        faceCharacterPos(player, new Vec3(target.getX(), target.getEyeY() - 0.2, target.getZ()));
    }

    private static void faceCharacterPos(LocalPlayer player, Vec3 targetPos) {
        Vec3 eye = player.getEyePosition();
        double dx = targetPos.x - eye.x;
        double dz = targetPos.z - eye.z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);

        player.yBodyRot = yaw;
        player.yHeadRot = yaw;
    }

    /**
     * Moves and dodges relative to the player's current camera angle so the screen never has to rotate.
     */
    private static void moveAndDodge(
            Minecraft client,
            LivingEntity target,
            double stopDistance,
            boolean dodgeStrafe,
            boolean jumpCrits
    ) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        strafeTimer++;
        if (strafeTimer > 18 || player.horizontalCollision) {
            strafeDir = -strafeDir;
            strafeTimer = 0;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float diff = Mth.wrapDegrees(targetYaw - player.getYRot());
        double rad = Math.toRadians(diff);

        double forwardIntent = dist > stopDistance ? 1.0 : (dist < stopDistance - 0.7 ? -0.5 : 0.0);
        double strafeIntent = (dodgeStrafe && dist <= 4.5) ? strafeDir * 0.85 : 0.0;

        // Convert world-relative intent into camera-relative WASD presses
        double moveForward = forwardIntent * Math.cos(rad) - strafeIntent * Math.sin(rad);
        double moveLeft = forwardIntent * Math.sin(rad) + strafeIntent * Math.cos(rad);

        client.options.keyUp.setDown(moveForward > 0.25);
        client.options.keyDown.setDown(moveForward < -0.25);
        client.options.keyLeft.setDown(moveLeft < -0.25);
        client.options.keyRight.setDown(moveLeft > 0.25);
        client.options.keySprint.setDown(moveForward > 0.25);

        boolean shouldJump = (player.horizontalCollision && player.onGround())
                || (jumpCrits && dist <= 3.8 && player.onGround());
        client.options.keyJump.setDown(shouldJump);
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
                faceCharacterPos(client.player, hitVec);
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
        faceCharacterPos(player, hitVec);

        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, basePos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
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
