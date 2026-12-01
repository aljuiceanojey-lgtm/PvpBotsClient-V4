package com.probot;

import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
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
    private static int webCooldown = 0;
    private static int chestSwapCooldown = 0;
    private static int maceSwingCooldown = 0;

    // Prevents multiple slot/inventory packets in the same tick ("Bad packet" fix)
    private static boolean swappedSlotThisTick = false;

    // Dodge strafe state
    private static int strafeTimer = 0;
    private static int strafeDir = 1;

    // Auto Totem timer
    private static int totemMissingTicks = 0;

    // Eating Golden Apple state
    private static boolean eatingGap = false;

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
        client.options.keyUse.setDown(false);
        eatingGap = false;
    }

    public static void tick(Minecraft client) {
        if (client.player == null || client.level == null || client.gameMode == null) {
            return;
        }

        swappedSlotThisTick = false;

        if (pearlCooldown > 0) pearlCooldown--;
        if (actionDelay > 0) actionDelay--;
        if (windChargeCooldown > 0) windChargeCooldown--;
        if (lungeCooldown > 0) lungeCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;
        if (webCooldown > 0) webCooldown--;
        if (chestSwapCooldown > 0) chestSwapCooldown--;
        if (maceSwingCooldown > 0) maceSwingCooldown--;

        // 1. Always run Auto Totem with configurable delay (1ms / 1s / 2s)
        if (tickAutoTotem(client)) {
            return;
        }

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

    private static boolean tickAutoTotem(Minecraft client) {
        if (!TargetSettings.autoTotem) {
            totemMissingTicks = 0;
            return false;
        }

        LocalPlayer player = client.player;
        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            totemMissingTicks = 0;
            return false;
        }

        totemMissingTicks++;
        if (totemMissingTicks < TargetSettings.totemDelay.getTicks()) {
            return false;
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
            swappedSlotThisTick = true;
            totemMissingTicks = 0;
            return true;
        }
        return false;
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
        AABB box = player.getBoundingBox().inflate(36.0);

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

    /**
     * Pro CPVP Bot:
     * - Low HP: Web enemy (1 web) -> Run away -> Eat Golden Apple
     * - Normal HP: Place 1 Cobweb if enemy isn't webbed -> Dodge strafe + Jump Crits
     */
    private static void tickSword(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);
        float hp = player.getHealth() + player.getAbsorptionAmount();

        // Low HP survival mode: Web enemy once, run away, and eat Golden Apple
        boolean needHeal = TargetSettings.autoRunAndGap
                && (hp <= 9.0F || (eatingGap && hp < 16.0F))
                && hasGoldenApple(player);

        if (needHeal) {
            // If enemy is close and not webbed yet, trap them with 1 web before running
            if (TargetSettings.autoWeb && dist <= 4.0 && webCooldown == 0 && !isTargetInWeb(client, target)) {
                if (tryPlaceSingleWeb(client, target)) {
                    return;
                }
            }

            eatingGap = true;
            faceCharacterAway(player, target);
            moveAwayFromTarget(client, target);

            if (equipGoldenApple(client)) {
                client.options.keyUse.setDown(true);
            }
            return;
        } else if (eatingGap) {
            client.options.keyUse.setDown(false);
            eatingGap = false;
        }

        // Place ONLY ONE Cobweb on the enemy if they are not already in a web
        if (TargetSettings.autoWeb && dist <= 3.8 && webCooldown == 0 && !isTargetInWeb(client, target)) {
            if (tryPlaceSingleWeb(client, target)) {
                return;
            }
        }

        equipBestSword(client);
        faceCharacterOnly(player, target);

        // Dodge enemy by strafing left/right and jumping for critical hits
        moveAndDodge(client, target, 2.3, true, true);

        if (dist <= 3.7) {
            boolean isCritFalling = !player.onGround() && player.fallDistance > 0.06F;
            float cooldown = player.getAttackStrengthScale(0.0F);

            if ((isCritFalling && cooldown >= 0.82F) || cooldown >= 0.95F) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    private static boolean isTargetInWeb(Minecraft client, LivingEntity target) {
        BlockPos pos = target.blockPosition();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (client.level.getBlockState(pos.offset(dx, dy, dz)).is(Blocks.COBWEB)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean tryPlaceSingleWeb(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetFeet = target.blockPosition();

        if (!client.level.getBlockState(targetFeet).isAir()) {
            return false;
        }
        if (client.level.getBlockState(targetFeet.below()).isAir()) {
            return false;
        }
        if (!selectItem(client, Items.COBWEB)) {
            return false;
        }

        placeOnTop(client, targetFeet.below());
        webCooldown = 70; // 3.5s cooldown so it only places ONE web
        actionDelay = 2;
        return true;
    }

    private static boolean hasGoldenApple(LocalPlayer player) {
        return hasItemInHotbar(player, Items.ENCHANTED_GOLDEN_APPLE)
                || hasItemInHotbar(player, Items.GOLDEN_APPLE);
    }

    private static boolean equipGoldenApple(Minecraft client) {
        if (selectItem(client, Items.ENCHANTED_GOLDEN_APPLE)) {
            return true;
        }
        return selectItem(client, Items.GOLDEN_APPLE);
    }

    /**
     * Speed Elytra Mace Bot:
     * - Auto swaps Elytra onto chestplate slot to glide/boost with speed toward target
     * - Uses Wind Charge / Firework / Spear lunge for high speed air dive
     * - Does NOT punch spam on ground; waits for falling speed, then auto-swaps Chestplate + Mace for 1-hit smash
     */
    private static void tickMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);

        double dist = player.distanceTo(target);
        boolean airborne = !player.onGround();
        boolean fallingFast = airborne && (player.fallDistance > 1.2F || player.getDeltaMovement().y < -0.12);

        faceCharacterOnly(player, target);
        moveAndDodge(client, target, 1.4, true, false);

        // 1. AUTO SWAP CHESTPLATE + MACE SMASH when falling onto the enemy
        if ((fallingFast || player.isFallFlying()) && dist <= 4.6 && maceSwingCooldown == 0) {
            // Auto swap Chestplate back on right before hitting
            if (isWearingElytra(player)) {
                swapChestArmor(client, false);
            }

            if (selectItem(client, Items.MACE)) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                maceSwingCooldown = 10;
                return;
            }
        }

        // 2. If airborne and not gliding yet, equip Elytra and activate glide + speed boost
        if (airborne && dist > 3.2 && hasElytraAvailable(player)) {
            if (!isWearingElytra(player)) {
                swapChestArmor(client, true);
                return;
            }

            if (!player.isFallFlying() && player.getDeltaMovement().y < 0.0) {
                player.startFallFlying();
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
            }

            if (player.isFallFlying()) {
                // Speed glide boost toward target
                Vec3 dir = target.position().add(0, 1.0, 0).subtract(player.position()).normalize();
                player.setDeltaMovement(dir.x * 1.35, dir.y * 0.85, dir.z * 1.35);

                if (fireworkCooldown == 0 && selectItem(client, Items.FIREWORK_ROCKET)) {
                    client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                    player.swing(InteractionHand.MAIN_HAND);
                    fireworkCooldown = 18;
                    return;
                }
            }
        }

        // 3. Spear Lunge for extra speed when closing distance
        if (dist > 3.2 && dist <= 8.5 && lungeCooldown == 0 && equipSpearOrTrident(client)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            Vec3 dir = target.position().subtract(player.position()).normalize();
            player.setDeltaMovement(dir.x * 1.15, Math.max(player.getDeltaMovement().y, 0.48), dir.z * 1.15);
            lungeCooldown = 20;
            return;
        }

        // 4. Launch into the air using Wind Charge (or Jump if no Wind Charge)
        if (player.onGround() && dist <= 9.0) {
            if (windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
                client.options.keyJump.setDown(true);
                client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                player.swing(InteractionHand.MAIN_HAND);
                Vec3 dir = target.position().subtract(player.position()).normalize();
                player.setDeltaMovement(dir.x * 0.65, 0.95, dir.z * 0.65);
                windChargeCooldown = 14;
                return;
            } else {
                client.options.keyJump.setDown(true);
            }
        }
    }

    private static boolean isWearingElytra(LocalPlayer player) {
        return player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
    }

    private static boolean hasElytraAvailable(LocalPlayer player) {
        if (isWearingElytra(player)) return true;
        return findInventorySlot(player, Items.ELYTRA) != -1;
    }

    /**
     * Safely swaps between Elytra and Chestplate in Chest Armor Slot (slot 6) with cooldown to avoid Bad Packet kicks.
     */
    private static void swapChestArmor(Minecraft client, boolean equipElytra) {
        if (chestSwapCooldown > 0 || swappedSlotThisTick) {
            return;
        }

        LocalPlayer player = client.player;
        int slot = equipElytra ? findInventorySlot(player, Items.ELYTRA) : findBestChestplateSlot(player);
        if (slot == -1) {
            return;
        }

        if (slot < 9) {
            // Single atomic SWAP packet between Chest slot (6) and Hotbar slot (0..8)
            client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId,
                    6,
                    slot,
                    ClickType.SWAP,
                    player
            );
            swappedSlotThisTick = true;
            chestSwapCooldown = 6;
        }
    }

    private static int findBestChestplateSlot(LocalPlayer player) {
        Item[] chests = {
            Items.NETHERITE_CHESTPLATE,
            Items.DIAMOND_CHESTPLATE,
            Items.IRON_CHESTPLATE,
            Items.GOLDEN_CHESTPLATE,
            Items.CHAINMAIL_CHESTPLATE,
            Items.LEATHER_CHESTPLATE
        };

        for (Item chest : chests) {
            int slot = findInventorySlot(player, chest);
            if (slot != -1) {
                return slot;
            }
        }
        return -1;
    }

    private static void tickCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);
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

    /**
     * Rotates ONLY the character body/head visually without touching the player's camera/screen.
     */
    private static void faceCharacterOnly(LocalPlayer player, Entity target) {
        faceCharacterPos(player, new Vec3(target.getX(), target.getEyeY() - 0.2, target.getZ()));
    }

    private static void faceCharacterAway(LocalPlayer player, Entity target) {
        Vec3 eye = player.getEyePosition();
        double dx = eye.x - target.getX();
        double dz = eye.z - target.getZ();
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);

        player.yBodyRot = yaw;
        player.yHeadRot = yaw;
    }

    private static void faceCharacterPos(LocalPlayer player, Vec3 targetPos) {
        Vec3 eye = player.getEyePosition();
        double dx = targetPos.x - eye.x;
        double dz = targetPos.z - eye.z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);

        player.yBodyRot = yaw;
        player.yHeadRot = yaw;
    }

    private static void moveAwayFromTarget(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dx = player.getX() - target.getX();
        double dz = player.getZ() - target.getZ();
        float awayYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float diff = Mth.wrapDegrees(awayYaw - player.getYRot());
        double rad = Math.toRadians(diff);

        double moveForward = Math.cos(rad);
        double moveLeft = Math.sin(rad);

        client.options.keyUp.setDown(moveForward > 0.25);
        client.options.keyDown.setDown(moveForward < -0.25);
        client.options.keyLeft.setDown(moveLeft < -0.25);
        client.options.keyRight.setDown(moveLeft > 0.25);
        client.options.keySprint.setDown(moveForward > 0.25);
        client.options.keyJump.setDown(player.horizontalCollision && player.onGround());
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
        if (strafeTimer > 16 || player.horizontalCollision) {
            strafeDir = -strafeDir;
            strafeTimer = 0;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float diff = Mth.wrapDegrees(targetYaw - player.getYRot());
        double rad = Math.toRadians(diff);

        double forwardIntent = dist > stopDistance ? 1.0 : (dist < stopDistance - 0.7 ? -0.5 : 0.0);
        double strafeIntent = (dodgeStrafe && dist <= 4.8) ? strafeDir * 0.9 : 0.0;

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

    /**
     * Clean vanilla slot selection (no duplicate ServerboundSetCarriedItemPacket to avoid Bad Packet kicks).
     */
    private static boolean selectItem(Minecraft client, Item item) {
        LocalPlayer player = client.player;
        if (player.getMainHandItem().is(item)) {
            return true;
        }
        if (swappedSlotThisTick) {
            return false;
        }

        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                player.getInventory().setSelectedSlot(i);
                swappedSlotThisTick = true;
                return true;
            }
        }
        return false;
    }

    private static boolean equipSpearOrTrident(Minecraft client) {
        LocalPlayer player = client.player;
        ItemStack main = player.getMainHandItem();
        if (!main.isEmpty()) {
            String mainId = BuiltInRegistries.ITEM.getKey(main.getItem()).getPath();
            if (mainId.contains("spear") || main.is(Items.TRIDENT)) {
                return true;
            }
        }
        if (swappedSlotThisTick) {
            return false;
        }

        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (id.contains("spear") || stack.is(Items.TRIDENT)) {
                player.getInventory().setSelectedSlot(i);
                swappedSlotThisTick = true;
                return true;
            }
        }
        return false;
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
