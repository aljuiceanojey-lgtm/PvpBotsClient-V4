package com.probot;

import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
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

    // Hit-Crystal combo state
    private static boolean didHitBeforeCrystal = false;
    private static int hitCrystalTimer = 0;

    // Dodge strafe state
    private static int strafeTimer = 0;
    private static int strafeDir = 1;

    // Auto Totem timer
    private static int totemMissingTicks = 0;

    // Eating Golden Apple state (only for Sword CPVP mode)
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

        // 1. Auto Totem with configurable delay (1ms / 1s / 2s)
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
     * Sword CPVP Bot (with 1-Web + Low HP Run & Gap)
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

        if (TargetSettings.autoWeb && dist <= 3.8 && webCooldown == 0 && !isTargetInWeb(client, target)) {
            if (tryPlaceSingleWeb(client, target)) {
                return;
            }
        }

        attackWithSwordAggressively(client, target);
    }

    /**
     * Aggressive Sword Attack (Used when fighting back in Crystal Mode - NEVER runs away!)
     */
    private static void attackWithSwordAggressively(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        equipBestSword(client);
        faceCharacterOnly(player, target);
        moveAggressiveToward(client, target, 1.8, true, true);

        if (dist <= 3.8) {
            boolean isCritFalling = !player.onGround() && player.getDeltaMovement().y < -0.06;
            float cooldown = player.getAttackStrengthScale(0.0F);

            if ((isCritFalling && cooldown >= 0.80F) || cooldown >= 0.92F) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    /**
     * SPEED ELYTRA MACE BOT:
     * 1. On ground -> Jumps + throws Wind Charge straight down at feet (silent aim, screen doesn't move!)
     * 2. In air -> Auto-equips Elytra + activates glide + fires Firework Rocket toward enemy for speed dive!
     * 3. Spear / Trident lunge if available
     * 4. Right before impact -> Auto-swaps Chestplate back on + swaps to Mace + SMASHES enemy!
     */
    private static void tickMace(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);

        double dist = player.distanceTo(target);
        boolean airborne = !player.onGround();

        faceCharacterOnly(player, target);
        moveAggressiveToward(client, target, 1.2, true, false);

        // 1. MACE SMASH when airborne and within strike range of the enemy!
        if (airborne && dist <= 4.5 && player.getDeltaMovement().y < -0.05 && maceSwingCooldown == 0) {
            // Auto swap Chestplate back on right before hitting
            if (isWearingElytra(player)) {
                swapChestArmor(client, false);
            }

            if (selectItem(client, Items.MACE)) {
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                maceSwingCooldown = 8;
                return;
            }
        }

        // 2. IN AIR: Auto-swap to Elytra + Glide + Firework Rocket speed boost toward target!
        if (airborne && dist > 2.8) {
            if (hasElytraAvailable(player) && !isWearingElytra(player)) {
                swapChestArmor(client, true);
            }

            if (isWearingElytra(player)) {
                // Rapidly tap jump in mid-air so client starts Elytra flying
                client.options.keyJump.setDown(player.tickCount % 2 == 0);

                // Use Firework Rocket aimed toward target for fast Elytra dive
                if (fireworkCooldown == 0 && selectItem(client, Items.FIREWORK_ROCKET)) {
                    useItemAtTargetSilent(client, target.position().add(0, 1.0, 0));
                    fireworkCooldown = 14;
                    return;
                }
            }

            // Spear / Trident lunge in air
            if (lungeCooldown == 0 && equipSpearOrTrident(client)) {
                useItemAtTargetSilent(client, target.position().add(0, 0.8, 0));
                lungeCooldown = 18;
                return;
            }

            // Pre-hold Mace while falling toward target
            if (dist <= 6.0) {
                selectItem(client, Items.MACE);
            }
            return;
        }

        // 3. ON GROUND: Throw Wind Charge straight down (90° pitch silent aim) + Jump to launch high & fast!
        if (player.onGround() && dist <= 12.0) {
            if (windChargeCooldown == 0 && selectItem(client, Items.WIND_CHARGE)) {
                client.options.keyJump.setDown(true);
                player.jumpFromGround();
                // Silent aim straight down (pitch 90) so Wind Charge blasts under your feet without moving screen
                useItemWithCustomRotationSilent(client, player.getYRot(), 90.0F);
                windChargeCooldown = 12;
                return;
            }

            // If no Wind Charge, Spear lunge or jump + attack
            if (lungeCooldown == 0 && equipSpearOrTrident(client)) {
                client.options.keyJump.setDown(true);
                useItemAtTargetSilent(client, target.position().add(0, 0.8, 0));
                lungeCooldown = 18;
                return;
            }

            client.options.keyJump.setDown(true);
            if (dist <= 3.7 && player.getAttackStrengthScale(0.0F) >= 0.9F) {
                if (selectItem(client, Items.MACE) || equipBestSword(client)) {
                    client.gameMode.attack(player, target);
                    player.swing(InteractionHand.MAIN_HAND);
                }
            }
        }
    }

    /**
     * AGGRESSIVE PRO CRYSTAL BOT (NEVER runs away! Always fights back & pearls into hole):
     * 1. Enemy in hole or far -> Silent-aim Ender Pearl directly into their hole / feet!
     * 2. Pushes forward aggressively (never backs up or runs away).
     * 3. Same level / close -> Hit enemy with Sword first (Hit-Crystal combo) then places & pops crystal.
     * 4. Stuck / in hole -> Places protective Obsidian + charges & detonates Respawn Anchor.
     */
    private static void tickCrystal(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        client.options.keyUse.setDown(false);
        eatingGap = false;

        double dist = player.distanceTo(target);
        boolean enemyInHole = isEntityInHole(client, target);

        // 1. Auto Pearl directly into enemy's hole (or when distance > 5.5)
        if (TargetSettings.autoPearl && pearlCooldown == 0) {
            boolean shouldPearlIntoHole = enemyInHole && dist > 1.5 && dist <= 14.0;
            boolean shouldPearlGapClose = dist > 6.0;

            if ((shouldPearlIntoHole || shouldPearlGapClose) && selectItem(client, Items.ENDER_PEARL)) {
                // Aim slightly above enemy's feet/hole so pearl lands right inside their hole!
                Vec3 holeAim = target.position().add(0, enemyInHole ? 1.1 : 1.35, 0);
                useItemAtTargetSilent(client, holeAim);
                pearlCooldown = 28;
                return;
            }
        }

        // Always push in and fight back—NEVER back away!
        moveAggressiveToward(client, target, 1.3, !enemyInHole, false);

        // 2. Detonate nearby End Crystal immediately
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

        // 3. Same level & close -> Hit enemy first with Sword (Hit-Crystal combo!)
        boolean sameLevelClose = Math.abs(player.getY() - target.getY()) <= 1.2 && dist <= 3.4;
        if (sameLevelClose && !didHitBeforeCrystal && player.getAttackStrengthScale(0.0F) >= 0.85F) {
            equipBestSword(client);
            faceCharacterOnly(player, target);
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            didHitBeforeCrystal = true;
            hitCrystalTimer = 12;
            actionDelay = 1;
            return;
        }

        boolean stuckOrInHole = dist <= 2.7 || player.horizontalCollision || enemyInHole;

        // 4. If stuck/in hole with enemy, use Safe Anchor + Protective Obsidian
        if (stuckOrInHole && TargetSettings.autoAnchor && trySafeAnchorWithObsidian(client, target)) {
            return;
        }

        // 5. Smart & Safe Crystal Placement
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
                    obsidianCooldown = 10;
                    actionDelay = 1;
                    return;
                }
            }
        }

        // 6. Fallback Safe Anchor
        if (TargetSettings.autoAnchor && trySafeAnchorWithObsidian(client, target)) {
            return;
        }

        // 7. Fight back aggressively with Sword (NO running away!)
        attackWithSwordAggressively(client, target);
    }

    /**
     * Sends the exact aim rotation inside the UseItem packet while keeping the player's screen 100% still.
     */
    private static void useItemAtTargetSilent(Minecraft client, Vec3 targetPos) {
        LocalPlayer player = client.player;
        Vec3 eye = player.getEyePosition();
        double dx = targetPos.x - eye.x;
        double dy = targetPos.y - eye.y;
        double dz = targetPos.z - eye.z;
        double flatDist = Math.sqrt(dx * dx + dz * dz);

        float aimYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float aimPitch = (float) (-Math.toDegrees(Math.atan2(dy, flatDist)));

        useItemWithCustomRotationSilent(client, aimYaw, aimPitch);
    }

    private static void useItemWithCustomRotationSilent(Minecraft client, float aimYaw, float aimPitch) {
        LocalPlayer player = client.player;
        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();

        // Temporarily set rotation so ServerboundUseItemPacket sends the exact throw angle
        player.setYRot(aimYaw);
        player.setXRot(aimPitch);
        player.yBodyRot = aimYaw;
        player.yHeadRot = aimYaw;

        client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        player.swing(InteractionHand.MAIN_HAND);

        // Immediately restore camera rotation on the same tick so the screen never moves!
        player.setYRot(savedYaw);
        player.setXRot(savedPitch);
    }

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

    private static boolean trySafeAnchorWithObsidian(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        if (!hasItemInHotbar(player, Items.RESPAWN_ANCHOR) || !hasItemInHotbar(player, Items.GLOWSTONE)) {
            return false;
        }

        if (TargetSettings.autoObsidian && obsidianCooldown == 0 && !isEntityInHole(client, player)) {
            BlockPos safetyObby = findSafetyObsidianSpot(client, target);
            if (safetyObby != null && selectItem(client, Items.OBSIDIAN)) {
                placeBlockAt(client, safetyObby);
                obsidianCooldown = 12;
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

    private static BlockPos findSafetyObsidianSpot(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos candidate = player.blockPosition().relative(dir);
            if (candidate.equals(target.blockPosition())) continue;

            if (client.level.getBlockState(candidate).isAir()
                    && hasAdjacentSolidBlock(client, candidate)
                    && client.level.getEntities(null, new AABB(candidate)).isEmpty()) {
                double d = target.distanceToSqr(Vec3.atCenterOf(candidate));
                if (d < bestDist) {
                    bestDist = d;
                    best = candidate;
                }
            }
        }
        return best;
    }

    private static EndCrystal findSafeCrystalToDetonate(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        AABB search = target.getBoundingBox().inflate(4.5);
        List<EndCrystal> crystals = client.level.getEntitiesOfClass(EndCrystal.class, search);

        for (EndCrystal crystal : crystals) {
            if (player.distanceTo(crystal) > 4.5) continue;

            double targetDist = target.distanceToSqr(crystal);
            double selfDist = player.distanceToSqr(crystal);

            boolean safeForPlayer = targetDist <= selfDist + 2.0
                    || crystal.getY() >= player.getY() + 0.5
                    || player.getHealth() + player.getAbsorptionAmount() >= 10.0F;

            if (safeForPlayer) {
                return crystal;
            }
        }
        return null;
    }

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

                    Vec3 crystalCenter = Vec3.atCenterOf(crystalPos);
                    double targetDist = target.distanceToSqr(crystalCenter);
                    double selfDist = player.distanceToSqr(crystalCenter);

                    if (selfDist < 2.0 && targetDist > selfDist) continue;

                    double score = (selfDist * 0.6) - targetDist;
                    if (score > bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos findSmartObsidianSpot(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        BlockPos targetFeet = target.blockPosition();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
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
            if (selfDist < 2.0) continue;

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
        return player.inventoryMenu.getSlot(6).getItem().is(Items.ELYTRA);
    }

    private static boolean hasElytraAvailable(LocalPlayer player) {
        if (isWearingElytra(player)) return true;
        return findInventorySlot(player, Items.ELYTRA) != -1;
    }

    /**
     * Swaps Elytra <-> Chestplate from EITHER hotbar (slots 0..8) OR main inventory (slots 9..35).
     */
    private static void swapChestArmor(Minecraft client, boolean equipElytra) {
        if (chestSwapCooldown > 0) {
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
        } else {
            // Swap between inventory slot (9..35) and Chest Armor slot (6) via offhand button (40) or pickup
            client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId,
                    slot,
                    0,
                    ClickType.PICKUP,
                    player
            );
            client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId,
                    6,
                    0,
                    ClickType.PICKUP,
                    player
            );
            client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId,
                    slot,
                    0,
                    ClickType.PICKUP,
                    player
            );
        }
        chestSwapCooldown = 5;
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

    private static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    private static void moveAwayFromTarget(Minecraft client, LivingEntity target) {
        LocalPlayer player = client.player;
        double dx = player.getX() - target.getX();
        double dz = player.getZ() - target.getZ();
        double awayYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double diff = wrapDegrees(awayYaw - player.getYRot());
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
     * Aggressive forward + strafe movement (NEVER walks backward / never runs away from enemy).
     */
    private static void moveAggressiveToward(
            Minecraft client,
            LivingEntity target,
            double stopDistance,
            boolean dodgeStrafe,
            boolean jumpCrits
    ) {
        LocalPlayer player = client.player;
        double dist = player.distanceTo(target);

        strafeTimer++;
        if (strafeTimer > 14 || player.horizontalCollision) {
            strafeDir = -strafeDir;
            strafeTimer = 0;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double targetYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double diff = wrapDegrees(targetYaw - player.getYRot());
        double rad = Math.toRadians(diff);

        // Always push forward toward the enemy (0.0 when right on top of them, NEVER negative!)
        double forwardIntent = dist > stopDistance ? 1.0 : 0.35;
        double strafeIntent = (dodgeStrafe && dist <= 4.5) ? strafeDir * 0.75 : 0.0;

        double moveForward = forwardIntent * Math.cos(rad) - strafeIntent * Math.sin(rad);
        double moveLeft = forwardIntent * Math.sin(rad) + strafeIntent * Math.cos(rad);

        client.options.keyUp.setDown(moveForward > 0.20);
        client.options.keyDown.setDown(moveForward < -0.20);
        client.options.keyLeft.setDown(moveLeft < -0.20);
        client.options.keyRight.setDown(moveLeft > 0.20);
        client.options.keySprint.setDown(true);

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

        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                player.getInventory().setSelectedSlot(i);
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

        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (id.contains("spear") || stack.is(Items.TRIDENT)) {
                player.getInventory().setSelectedSlot(i);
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
