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
    private static int obsidianCooldown = 0;
    private static int windChargeCooldown = 0;
    private static int lungeCooldown = 0;
    private static int fireworkCooldown = 0;
    private static int webCooldown = 0;
    private static int chestSwapCooldown = 0;
    private static int maceSwingCooldown = 0;

    // Prevents multiple slot/inventory packets in the same tick ("Bad packet" fix)
    private static boolean swappedSlotThisTick = false;

    // Hit-Crystal combo state (hit enemy first, then place crystal)
    private static boolean didHitBeforeCrystal = false;
    private static int hitCrystalTimer = 0;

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
        if (obsidianCooldown > 0) obsidianCooldown--;
        if (windChargeCooldown > 0) windChargeCooldown--;
        if (lungeCooldown > 0) lungeCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;
        if (webCooldown > 0) webCooldown--;
        if (chestSwapCooldown > 0) chestSwapCooldown--;
        if (maceSwingCooldown > 0) maceSwingCooldown--;
        if (hitCrystalTimer > 0) {
            hitCrystalTimer--;
            if (hitCrystalTimer == 0) {
                didHitBeforeCrystal = false;
            }
        }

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

        boolean needHeal = TargetSettings.autoRunAndGap
                && (hp <= 9.0F || (eatingGap && hp < 16.0F))
                && hasGoldenApple(player);

        if (needHeal) {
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

    /**
     * 100% LEGIT Auto Mace Bot (No velocity/fly hacks!):
     * - Uses natural Wind Charge jump or Firework glide
     * - Auto swaps Elytra -> Chestplate + Mace right before landing the smash
     */
    private static void tickMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);

        double dist = player.distanceTo(target);
        boolean airborne = !player.onGround();
        boolean fallingReady = airborne && player.fallDistance > 1.25F;

        faceCharacterOnly(player, target);
        moveAndDodge(client, target, 1.6, true, false);

        // 1. Legit Mid-Air Mace Smash: Swap back to Chestplate + Mace right before hitting enemy
        if ((fallingReady || player.isFallFlying()) && dist <= 4.2 && maceSwingCooldown == 0) {
            if (isWearingElytra(player)) {
                swapChestArmor(client, false);
            }

            if (selectItem(client, Items.MACE)) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                maceSwingCooldown = 12;
                return;
            }
        }

        // 2. Legit Elytra Glide + Firework (NO setDeltaMovement fly hacks)
        if (airborne && dist > 3.5 && hasElytraAvailable(player)) {
            if (!isWearingElytra(player)) {
                swapChestArmor(client, true);
                return;
            }

            if (!player.isFallFlying() && player.fallDistance > 0.6F) {
                player.startFallFlying();
                player.connection.send(new ServerboundPlayerCommandPacket(
                        player,
                        ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                ));
            }

            if (player.isFallFlying() && dist > 5.0 && fireworkCooldown == 0 && selectItem(client, Items.FIREWORK_ROCKET)) {
                client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                player.swing(InteractionHand.MAIN_HAND);
                fireworkCooldown = 25;
                return;
            }
        }

        // 3. Legit Spear / Trident right-click (no artificial velocity boost)
        if (dist > 3.2 && dist <= 7.0 && lungeCooldown == 0 && equipSpearOrTrident(client)) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            player.swing(InteractionHand.MAIN_HAND);
            lungeCooldown = 25;
            return;
        }

        // 4. Legit Wind Charge jump when on ground near enemy
        if (player.onGround() && dist <= 6.5) {
            if (isWearingElytra(player)) {
                swapChestArmor(client, false);
            }

            if (windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
                client.options.keyJump.setDown(true);
                BlockPos below = player.blockPosition().below();
                Vec3 hitVec = Vec3.atCenterOf(below).add(0, 0.5, 0);
                BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, below, false);
                client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                player.swing(InteractionHand.MAIN_HAND);
                windChargeCooldown = 18;
            } else {
                client.options.keyJump.setDown(dist <= 4.0);
            }
        }
    }

    /**
     * Smart & Safe Pro Crystal Bot:
     * 1. Enemy in a hole -> Pearl directly into their hole.
     * 2. Same level / close -> Hit enemy first (Hit-Crystal combo) then place & pop crystal.
     * 3. Safe Crystal -> Only places/detonates crystals that deal more damage to the enemy than to you.
     * 4. Anchor -> Moves toward hole, places protective Obsidian, and detonates Anchor safely.
     */
    private static void tickCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);
        double dist = player.distanceTo(target);
        boolean enemyInHole = isEntityInHole(client, target);

        // 1. If enemy is inside a hole (or far away), Pearl directly into their hole!
        if (TargetSettings.autoPearl && pearlCooldown == 0) {
            boolean shouldPearlIntoHole = enemyInHole && dist > 1.8 && dist <= 12.0;
            boolean shouldPearlFar = dist > 8.5;

            if ((shouldPearlIntoHole || shouldPearlFar) && selectItem(client, Items.ENDER_PEARL)) {
                faceCharacterOnly(player, target);
                client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                player.swing(InteractionHand.MAIN_HAND);
                pearlCooldown = 35;
                return;
            }
        }

        // Move into hole or stay at safe crystal spacing
        moveAndDodge(client, target, enemyInHole ? 1.2 : 2.5, !enemyInHole, false);

        // 2. Detonate nearby SAFE End Crystal
        EndCrystal crystal = findSafeCrystalToDetonate(client, target);
        if (crystal != null) {
            faceCharacterOnly(player, crystal);
            client.gameMode.attack(player, crystal);
            player.swing(InteractionHand.MAIN_HAND);
            didHitBeforeCrystal = false;
            return;
        }

        if (actionDelay > 0) {
            return;
        }

        // 3. Same level / close range -> Hit enemy first for knockback (Hit-Crystal combo!)
        boolean sameLevelClose = Math.abs(player.getY() - target.getY()) <= 1.2 && dist <= 3.3;
        if (sameLevelClose && !didHitBeforeCrystal && player.getAttackStrengthScale(0.0F) >= 0.85F) {
            equipBestSword(client);
            faceCharacterOnly(player, target);
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            didHitBeforeCrystal = true;
            hitCrystalTimer = 14;
            actionDelay = 1;
            return;
        }

        boolean stuckOrInHole = dist <= 2.5 || player.horizontalCollision || enemyInHole;

        // 4. If stuck/in hole with enemy, use Safe Anchor + Protective Obsidian
        if (stuckOrInHole && TargetSettings.autoAnchor && trySafeAnchorWithObsidian(client, target)) {
            return;
        }

        // 5. Smart & Safe Crystal Placement (NO random obsidian spam)
        if (hasItemInHotbar(player, Items.END_CRYSTAL)) {
            BlockPos basePos = findSmartCrystalBase(client, target);
            if (basePos != null) {
                if (selectItem(client, Items.END_CRYSTAL)) {
                    placeOnTop(client, basePos);
                    actionDelay = 1;
                    return;
                }
            } else if (TargetSettings.autoObsidian && obsidianCooldown == 0 && selectItem(client, Items.OBSIDIAN)) {
                BlockPos smartObbySpot = findSmartObsidianSpot(client, target);
                if (smartObbySpot != null) {
                    placeBlockAt(client, smartObbySpot);
                    obsidianCooldown = 12; // Prevents placing obsidian randomly everywhere
                    actionDelay = 1;
                    return;
                }
            }
        }

        // 6. Fallback Safe Anchor
        if (TargetSettings.autoAnchor && trySafeAnchorWithObsidian(client, target)) {
            return;
        }

        // 7. Fallback to Sword CPVP
        tickSword(client, target);
    }

    /**
     * Checks if an entity is inside a 1x1 hole (surrounded on at least 3 of 4 horizontal sides).
     */
    private static boolean isEntityInHole(Minecraft client, LivingEntity entity) {
        BlockPos feet = entity.blockPosition();
        int solidSides = 0;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (!client.level.getBlockState(feet.relative(dir)).isAir()) {
                solidSides++;
            }
        }
        return solidSides >= 3;
    }

    /**
     * Anchors the enemy while placing a protective Obsidian block for safety / hole cover.
     */
    private static boolean trySafeAnchorWithObsidian(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        if (!hasItemInHotbar(player, Items.RESPAWN_ANCHOR) || !hasItemInHotbar(player, Items.GLOWSTONE)) {
            return false;
        }

        // Place protective obsidian between us and the enemy/anchor if exposed
        if (TargetSettings.autoObsidian && obsidianCooldown == 0 && !isEntityInHole(client, player)) {
            BlockPos safetyObby = findSafetyObsidianSpot(client, target);
            if (safetyObby != null && selectItem(client, Items.OBSIDIAN)) {
                placeBlockAt(client, safetyObby);
                obsidianCooldown = 14;
                actionDelay = 1;
                return true;
            }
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
     * Finds a spot right next to the player's feet toward the enemy to act as a hole wall / blast shield.
     */
    private static BlockPos findSafetyObsidianSpot(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        Vec3 toTarget = target.position().subtract(player.position());
        Direction facing = Direction.getNearest(toTarget.x, 0, toTarget.z);
        BlockPos shieldPos = player.blockPosition().relative(facing);

        if (shieldPos.equals(target.blockPosition())) {
            return null;
        }

        if (client.level.getBlockState(shieldPos).isAir()
                && hasAdjacentSolidBlock(client, shieldPos)
                && client.level.getEntities(null, new AABB(shieldPos)).isEmpty()) {
            return shieldPos;
        }
        return null;
    }

    /**
     * Only detonates crystals that are SAFE (closer to target than to player, or above player's feet shield).
     */
    private static EndCrystal findSafeCrystalToDetonate(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        AABB search = target.getBoundingBox().inflate(4.5);
        List<EndCrystal> crystals = client.level.getEntitiesOfClass(EndCrystal.class, search);

        for (EndCrystal crystal : crystals) {
            if (player.distanceTo(crystal) > 4.5) continue;

            double targetDist = target.distanceToSqr(crystal);
            double selfDist = player.distanceToSqr(crystal);

            // Safe if crystal is closer to enemy than to us, or we are at a safer/lower Y level
            boolean safeForPlayer = targetDist <= selfDist + 1.5
                    || crystal.getY() >= player.getY() + 0.8
                    || player.getHealth() + player.getAbsorptionAmount() >= 14.0F;

            if (safeForPlayer) {
                return crystal;
            }
        }
        return null;
    }

    /**
     * Finds the best existing Obsidian/Bedrock base that deals high damage to target and low damage to player.
     */
    private static BlockPos findSmartCrystalBase(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetPos = target.blockPosition();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 0; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = targetPos.offset(dx, dy, dz);
                    if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 19.0) continue;

                    BlockState state = client.level.getBlockState(pos);
                    if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;

                    BlockPos crystalPos = pos.above();
                    if (!client.level.getBlockState(crystalPos).isAir()) continue;

                    AABB crystalBox = new AABB(crystalPos).expandTowards(0, 1, 0);
                    if (!client.level.getEntities(null, crystalBox).isEmpty()) continue;

                    Vec3 crystalCenter = Vec3.atBottomCenterOf(crystalPos);
                    double targetDist = target.distanceToSqr(crystalCenter);
                    double selfDist = player.distanceToSqr(crystalCenter);

                    // Skip unsafe bases right at our own feet unless target is equally close
                    if (selfDist < 2.2 && targetDist > selfDist) continue;

                    double score = (selfDist * 0.7) - targetDist;
                    if (score > bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Places ONE smart Obsidian block at target's feet level (y - 1) on the side away from the player.
     */
    private static BlockPos findSmartObsidianSpot(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetFeet = target.blockPosition();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            // Place at target's floor level (targetFeet.below().relative(dir)) so the crystal sits at target's feet
            BlockPos baseSpot = targetFeet.below().relative(dir);
            BlockPos crystalSpace = baseSpot.above();

            if (player.distanceToSqr(Vec3.atCenterOf(baseSpot)) > 18.0) continue;
            if (!client.level.getBlockState(baseSpot).isAir()) continue;
            if (!client.level.getBlockState(crystalSpace).isAir()) continue;
            if (!hasAdjacentSolidBlock(client, baseSpot)) continue;

            if (!client.level.getEntities(null, new AABB(baseSpot)).isEmpty()) continue;
            if (!client.level.getEntities(null, new AABB(crystalSpace)).isEmpty()) continue;

            double targetDist = target.distanceToSqr(Vec3.atCenterOf(crystalSpace));
            double selfDist = player.distanceToSqr(Vec3.atCenterOf(crystalSpace));
            if (selfDist < 2.2) continue;

            double score = selfDist - targetDist;
            if (score > bestScore) {
                bestScore = score;
                best = baseSpot;
            }
        }
        return best;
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
        webCooldown = 70;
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

    private static boolean isWearingElytra(LocalPlayer player) {
        return player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
    }

    private static boolean hasElytraAvailable(LocalPlayer player) {
        if (isWearingElytra(player)) return true;
        return findInventorySlot(player, Items.ELYTRA) != -1;
    }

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
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 19.0) continue;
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
                    if (player.distanceToSqr(Vec3.atCenterOf(pos)) <= 19.0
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
