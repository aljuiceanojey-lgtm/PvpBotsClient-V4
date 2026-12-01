package com.probot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

public class CombatBot {
    private static final Direction[] HORIZONTAL_DIRS = {
        Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private static int crystalPlaceCooldown = 0;
    private static int crystalBreakCooldown = 0;
    private static int attackCooldown = 0;
    private static int webCooldown = 0;
    private static int pearlCooldown = 0;
    private static int obsidianCooldown = 0;
    private static int anchorCooldown = 0;
    private static int windChargeCooldown = 0;
    private static int fireworkCooldown = 0;
    private static int armorSwapCooldown = 0;
    private static int totemTickCounter = 0;

    private static int strafeTimer = 0;
    private static int strafeDir = 1;
    private static boolean isEatingGap = false;
    private static boolean didHitBeforeCrystal = false;
    private static boolean anchorCharged = false;

    // Auto Mace state machine: 0 = GROUND, 1 = CLIMBING_HIGH, 2 = DIVING_SMASH
    private static int macePhase = 0;
    private static int maceAirTicks = 0;
    private static int maceRocketsUsed = 0;

    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        Level level = client.level;
        if (player == null || level == null || !player.isAlive()) {
            stopMovement(client);
            resetMaceState();
            return;
        }

        // 1. Always run Auto Totem first
        tickAutoTotem(client, player);

        if (CombatMode.CURRENT == CombatMode.Mode.OFF) {
            if (isEatingGap) {
                client.options.keyUse.setDown(false);
                isEatingGap = false;
            }
            resetMaceState();
            return;
        }

        if (crystalPlaceCooldown > 0) crystalPlaceCooldown--;
        if (crystalBreakCooldown > 0) crystalBreakCooldown--;
        if (attackCooldown > 0) attackCooldown--;
        if (webCooldown > 0) webCooldown--;
        if (pearlCooldown > 0) pearlCooldown--;
        if (obsidianCooldown > 0) obsidianCooldown--;
        if (anchorCooldown > 0) anchorCooldown--;
        if (windChargeCooldown > 0) windChargeCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;
        if (armorSwapCooldown > 0) armorSwapCooldown--;

        LivingEntity target = findTarget(player, level);
        if (target == null) {
            stopMovement(client);
            resetMaceState();
            return;
        }

        switch (CombatMode.CURRENT) {
            case SWORD -> {
                resetMaceState();
                tickSword(client, player, level, target);
            }
            case CRYSTAL -> {
                resetMaceState();
                tickCrystal(client, player, level, target);
            }
            case MACE -> tickMace(client, player, target);
            default -> {}
        }
    }

    private static void resetMaceState() {
        macePhase = 0;
        maceAirTicks = 0;
        maceRocketsUsed = 0;
    }

    // =========================================================
    // 1. AUTO TOTEM (1ms / 1s / 2s)
    // =========================================================
    private static void tickAutoTotem(Minecraft client, LocalPlayer player) {
        if (!TargetSettings.autoTotem) {
            totemTickCounter = 0;
            return;
        }

        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            totemTickCounter = 0;
            return;
        }

        totemTickCounter++;
        if (totemTickCounter < TargetSettings.totemDelay.ticks) {
            return;
        }

        int totemSlot = findInventorySlot(player, Items.TOTEM_OF_UNDYING);
        if (totemSlot == -1 || client.gameMode == null) return;

        int containerSlot = totemSlot < 9 ? totemSlot + 36 : totemSlot;
        client.gameMode.handleInventoryMouseClick(
            player.inventoryMenu.containerId,
            containerSlot,
            40,
            ClickType.SWAP,
            player
        );
        totemTickCounter = 0;
    }

    // =========================================================
    // 2. AUTO CPVP SWORD BOT (Dodge + Crit + 1 Web + Low HP Gap)
    // =========================================================
    private static void tickSword(Minecraft client, LocalPlayer player, Level level, LivingEntity target) {
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        boolean lowHp = TargetSettings.autoRunAndGap && totalHp <= 9.0F;
        boolean needHeal = TargetSettings.autoRunAndGap && (lowHp || (isEatingGap && totalHp < 16.0F));

        if (needHeal) {
            if (TargetSettings.autoWeb && webCooldown == 0 && !isTargetInWeb(level, target) && player.distanceToSqr(target) <= 20.0) {
                int webSlot = findHotbarItem(player, Items.COBWEB);
                if (webSlot != -1) {
                    placeBlockAt(client, player, webSlot, target.blockPosition());
                    webCooldown = 70;
                }
            }

            int gapSlot = findHotbarItem(player, Items.ENCHANTED_GOLDEN_APPLE);
            if (gapSlot == -1) gapSlot = findHotbarItem(player, Items.GOLDEN_APPLE);

            if (gapSlot != -1) {
                selectSlot(player, gapSlot);
                moveAwayFromTarget(client, player, target);
                client.options.keyUse.setDown(true);
                isEatingGap = true;
                return;
            }
        }

        if (isEatingGap) {
            client.options.keyUse.setDown(false);
            isEatingGap = false;
        }

        double distSq = player.distanceToSqr(target);

        if (TargetSettings.autoWeb && webCooldown == 0 && distSq <= 16.0 && !isTargetInWeb(level, target)) {
            int webSlot = findHotbarItem(player, Items.COBWEB);
            if (webSlot != -1) {
                placeBlockAt(client, player, webSlot, target.blockPosition());
                webCooldown = 70;
                return;
            }
        }

        equipBestSword(player);
        moveAndDodge(client, player, target, 2.3);

        client.options.keyJump.setDown(distSq <= 14.0 && player.onGround());

        double dy = player.getDeltaMovement().y;
        boolean fallingCritReady = !player.onGround() && dy < -0.08;
        boolean cooldownReady = player.getAttackStrengthScale(0.5F) >= 0.92F;

        if (distSq <= 10.5 && attackCooldown == 0 && cooldownReady) {
            if (fallingCritReady || player.onGround()) {
                attackEntity(client, player, target);
                attackCooldown = 4;
            }
        }
    }

    private static void attackWithSwordAggressively(Minecraft client, LocalPlayer player, LivingEntity target) {
        if (isEatingGap) {
            client.options.keyUse.setDown(false);
            isEatingGap = false;
        }

        equipBestSword(player);
        moveAggressiveToward(client, player, target, 2.0);

        double distSq = player.distanceToSqr(target);
        client.options.keyJump.setDown(distSq <= 14.0 && player.onGround());

        if (distSq <= 11.5 && attackCooldown == 0 && player.getAttackStrengthScale(0.5F) >= 0.9F) {
            attackEntity(client, player, target);
            attackCooldown = 4;
        }
    }

    // =========================================================
    // 3. AUTO MACE BOT (High Altitude Elytra Climb -> Guaranteed Dive Smash)
    // =========================================================
    private static void tickMace(Minecraft client, LocalPlayer player, LivingEntity target) {
        int maceSlot = findHotbarItem(player, Items.MACE);
        int windChargeSlot = findHotbarItem(player, Items.WIND_CHARGE);
        int fireworkSlot = findHotbarItem(player, Items.FIREWORK_ROCKET);
        int spearSlot = findSpearOrTridentSlot(player);
        boolean hasElytra = isWearingElytra(player) || findInventorySlot(player, Items.ELYTRA) != -1;

        double distSq = player.distanceToSqr(target);
        double heightAboveTarget = player.getY() - target.getY();
        double dy = player.getDeltaMovement().y;

        faceCharacterOnly(player, target.getEyePosition());

        // ---------------- PHASE 0: ON THE GROUND ----------------
        if (player.onGround()) {
            macePhase = 0;
            maceAirTicks = 0;
            maceRocketsUsed = 0;
            client.options.keyUse.setDown(false);

            moveAggressiveToward(client, player, target, 1.5);

            // Launch high into the air with Wind Charge straight down
            if (windChargeSlot != -1 && windChargeCooldown == 0 && distSq <= 900.0) {
                selectSlot(player, windChargeSlot);
                client.options.keyJump.setDown(true);
                useItemWithCustomRotationSilent(client, player, player.getYRot(), 90.0F);
                windChargeCooldown = 12;
                macePhase = 1;
                return;
            }

            // If no Wind Charge, jump to start Elytra climb if we have Elytra + Firework
            if (hasElytra && fireworkSlot != -1 && distSq <= 900.0) {
                client.options.keyJump.setDown(true);
                macePhase = 1;
                return;
            }

            client.options.keyJump.setDown(false);

            // Close range fallback on ground
            if (distSq <= 11.5 && attackCooldown == 0) {
                if (maceSlot != -1) selectSlot(player, maceSlot);
                else if (spearSlot != -1) selectSlot(player, spearSlot);
                else equipBestSword(player);

                if (player.getAttackStrengthScale(0.5F) >= 0.9F) {
                    attackEntity(client, player, target);
                    attackCooldown = 4;
                }
            }
            return;
        }

        // ---------------- IN THE AIR ----------------
        maceAirTicks++;
        if (macePhase == 0) {
            macePhase = 1;
        }

        // Switch from CLIMBING_HIGH (1) to DIVING_SMASH (2) once high above target (>= 15 blocks)
        // or after using climb rockets, or after 22 air ticks so we NEVER get stuck in the air!
        boolean reachedHighPeak = heightAboveTarget >= 15.0;
        boolean finishedRocketClimb = maceRocketsUsed >= 2 && maceAirTicks >= 14;
        boolean noElytraGear = !hasElytra || fireworkSlot == -1;
        boolean airSafetyTimeout = maceAirTicks >= 22;

        if (macePhase == 1 && (reachedHighPeak || finishedRocketClimb || (noElytraGear && dy < -0.08 && maceAirTicks >= 6) || airSafetyTimeout)) {
            macePhase = 2;
        }

        // ---------------- PHASE 1: CLIMBING HIGH WITH ELYTRA + FIREWORK ----------------
        if (macePhase == 1) {
            moveDirectlyTowardInAir(client, player, target);

            // 1. Equip Elytra as soon as we leave the ground
            if (!isWearingElytra(player) && armorSwapCooldown == 0) {
                swapChestArmor(client, player, true);
                armorSwapCooldown = 2;
            }

            // 2. Tap jump cleanly in mid-air to open Elytra wings
            if (isWearingElytra(player) && (maceAirTicks == 2 || maceAirTicks == 5)) {
                client.options.keyJump.setDown(true);
            } else {
                client.options.keyJump.setDown(false);
            }

            // 3. Fire Firework Rocket steeply UPWARD (-76 pitch) toward target to climb very high
            if (isWearingElytra(player) && fireworkSlot != -1 && fireworkCooldown == 0 && maceAirTicks >= 3 && maceRocketsUsed < 2) {
                selectSlot(player, fireworkSlot);
                float[] rotsToTarget = getRotationsTo(player, target.position());
                float climbPitch = heightAboveTarget < 10.0 ? -76.0F : -58.0F;
                useItemWithCustomRotationSilent(client, player, rotsToTarget[0], climbPitch);
                maceRocketsUsed++;
                fireworkCooldown = 8;
                return;
            }

            // 4. Optional Spear lunge upward while climbing
            if (spearSlot != -1 && fireworkCooldown > 0 && maceAirTicks == 6) {
                selectSlot(player, spearSlot);
                useItemAtTargetSilent(client, player, new Vec3(target.getX(), target.getY() + 8.0, target.getZ()));
            }
            return;
        }

        // ---------------- PHASE 2: HIGH DIVE & MACE SMASH (0% Air Stuck) ----------------
        client.options.keyJump.setDown(false);
        moveDirectlyTowardInAir(client, player, target);

        // Immediately cancel Elytra flight by swapping back to Chestplate (or unequipping Elytra)
        // so the player drops straight down onto the enemy at full gravity!
        if (isWearingElytra(player) && armorSwapCooldown == 0) {
            forceCancelElytraAndEquipChestplate(client, player);
            armorSwapCooldown = 2;
        }

        // Hold the Mace while falling
        if (maceSlot != -1) {
            selectSlot(player, maceSlot);
        } else if (spearSlot != -1) {
            selectSlot(player, spearSlot);
        } else {
            equipBestSword(player);
        }

        // Execute the falling Mace Smash right as we reach the target
        if (distSq <= 22.0 && attackCooldown == 0) {
            attackEntity(client, player, target);
            attackCooldown = 4;
        }
    }

    // =========================================================
    // 4. AUTO CRYSTAL PVP BOT (Safe Path-Finding Pearl, Never Runs, Smart Obby/Anchor)
    // =========================================================
    private static void tickCrystal(Minecraft client, LocalPlayer player, Level level, LivingEntity target) {
        if (isEatingGap) {
            client.options.keyUse.setDown(false);
            isEatingGap = false;
        }

        double distSq = player.distanceToSqr(target);
        boolean enemyInHole = isEntityInHole(level, target);
        boolean playerInHole = isEntityInHole(level, player);
        boolean sameLevel = Math.abs(player.getY() - target.getY()) <= 1.25;

        // 1. SAFE AUTO PEARL: Finds a clear arc/path and never pearls into the floor or walls
        if (TargetSettings.autoPearl && pearlCooldown == 0) {
            boolean shouldPearlIntoHole = enemyInHole && distSq > 6.25 && distSq <= 900.0;
            boolean shouldPearlCloseGap = distSq > 42.0 && distSq <= 1600.0;

            if (shouldPearlIntoHole || shouldPearlCloseGap) {
                int pearlSlot = findHotbarItem(player, Items.ENDER_PEARL);
                if (pearlSlot != -1) {
                    float[] safePearlRots = findSafePearlRotation(level, player, target, enemyInHole);
                    if (safePearlRots != null) {
                        selectSlot(player, pearlSlot);
                        useItemWithCustomRotationSilent(client, player, safePearlRots[0], safePearlRots[1]);
                        pearlCooldown = 32;
                        return;
                    } else {
                        // Obstacle directly in front: strafe around it to find a clear pearl line
                        moveAroundObstacleToward(client, player, level, target);
                    }
                }
            }
        }

        // 2. Always move aggressively toward the enemy (never backs up)
        moveAggressiveToward(client, player, target, enemyInHole ? 0.8 : 2.2);

        // 3. Break existing End Crystal near the enemy if safe for us
        EndCrystal targetCrystal = findSafeCrystalToDetonate(level, player, target);
        if (targetCrystal != null && crystalBreakCooldown == 0) {
            attackEntity(client, player, targetCrystal);
            crystalBreakCooldown = 2;
            didHitBeforeCrystal = false;
            return;
        }

        // 4. Same level & close: Hit the enemy first with sword, then crystal
        if (sameLevel && distSq <= 11.5 && !didHitBeforeCrystal && attackCooldown == 0) {
            equipBestSword(player);
            if (player.getAttackStrengthScale(0.5F) >= 0.85F) {
                attackEntity(client, player, target);
                attackCooldown = 3;
                didHitBeforeCrystal = true;
                return;
            }
        }

        // 5. Auto Anchor when stuck/close or in hole: go in, place safety Obsidian, then Anchor
        if (TargetSettings.autoAnchor && anchorCooldown == 0 && (enemyInHole || playerInHole || distSq <= 12.0)) {
            if (trySafeAnchorWithObsidian(client, player, level, target)) {
                anchorCooldown = 10;
                return;
            }
        }

        // 6. Place & break End Crystal on valid Obsidian/Bedrock near enemy
        int crystalSlot = findHotbarItem(player, Items.END_CRYSTAL);
        if (crystalSlot != -1) {
            BlockPos bestBase = findSmartCrystalBase(level, player, target);
            if (bestBase != null && crystalPlaceCooldown == 0) {
                placeCrystalOnBase(client, player, crystalSlot, bestBase);
                crystalPlaceCooldown = 2;
                didHitBeforeCrystal = false;
                return;
            }

            // 7. Place 1 smart Obsidian at enemy feet level if no base exists
            if (bestBase == null && TargetSettings.autoObsidian && obsidianCooldown == 0) {
                int obbySlot = findHotbarItem(player, Items.OBSIDIAN);
                if (obbySlot != -1) {
                    BlockPos obbyPos = findSmartObsidianSpot(level, player, target);
                    if (obbyPos != null) {
                        placeBlockAt(client, player, obbySlot, obbyPos);
                        obsidianCooldown = 8;
                        return;
                    }
                }
            }
        }

        // 8. Fallback: fight aggressively with sword (never retreats)
        attackWithSwordAggressively(client, player, target);
    }

    // =========================================================
    // SAFE PEARL TRAJECTORY & PATH FINDER (Never Pearls Into Ground)
    // =========================================================
    private static float[] findSafePearlRotation(Level level, LocalPlayer player, LivingEntity target, boolean enemyInHole) {
        BlockPos tPos = target.blockPosition();
        Vec3 targetCenter = enemyInHole
            ? new Vec3(tPos.getX() + 0.5, tPos.getY() + 0.5, tPos.getZ() + 0.5)
            : new Vec3(target.getX(), target.getY() + 0.5, target.getZ());

        float[] baseRots = getRotationsTo(player, targetCenter);
        float baseYaw = baseRots[0];

        // Check straight ahead first, then left/right angles to curve around obstacles
        float[] yawOffsets = {0.0F, -6.0F, 6.0F, -12.0F, 12.0F, -20.0F, 20.0F, -30.0F, 30.0F};
        // Only upward/arc pitches (-10 to -56 degrees) so it NEVER throws a pearl down into the floor
        float[] pitches = enemyInHole
            ? new float[]{-26.0F, -32.0F, -38.0F, -44.0F, -20.0F, -50.0F, -15.0F, -56.0F}
            : new float[]{-12.0F, -18.0F, -24.0F, -30.0F, -8.0F, -36.0F, -42.0F, -48.0F};

        float[] bestRots = null;
        double bestScore = Double.MAX_VALUE;

        for (float yawOff : yawOffsets) {
            float testYaw = wrapDegrees(baseYaw + yawOff);
            for (float testPitch : pitches) {
                double score = simulatePearlPathScore(level, player, targetCenter, testYaw, testPitch);
                if (score >= 0.0 && score < bestScore) {
                    bestScore = score;
                    bestRots = new float[]{testYaw, testPitch};
                    if (score <= 1.2) {
                        return bestRots;
                    }
                }
            }
        }

        return bestRots;
    }

    private static double simulatePearlPathScore(Level level, LocalPlayer player, Vec3 targetCenter, float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);

        double vx = -Math.sin(yawRad) * Math.cos(pitchRad) * 1.5;
        double vy = -Math.sin(pitchRad) * 1.5;
        double vz = Math.cos(yawRad) * Math.cos(pitchRad) * 1.5;

        Vec3 startEye = player.getEyePosition();
        BlockPos startBlock = toBlockPos(startEye.x, startEye.y, startEye.z);
        Vec3 pos = startEye;
        Vec3 lastSafePos = pos;

        for (int tick = 0; tick < 50; tick++) {
            for (int step = 1; step <= 4; step++) {
                double frac = step / 4.0;
                Vec3 sample = new Vec3(pos.x + vx * frac, pos.y + vy * frac, pos.z + vz * frac);
                BlockPos sampleBlock = toBlockPos(sample.x, sample.y, sample.z);

                if (tick == 0 && sampleBlock.equals(startBlock)) {
                    continue;
                }

                if (!isPassableForPearl(level, sampleBlock)) {
                    // Reject any trajectory that hits the ground or wall near the player (< 4.2 blocks away)
                    if (tick <= 3 || distSqr(sample, startEye) < 17.6) {
                        return -1.0;
                    }

                    double distSqToTarget = distSqr(lastSafePos, targetCenter);
                    double yDiff = Math.abs(lastSafePos.y - targetCenter.y);
                    BlockPos landingBlock = toBlockPos(lastSafePos.x, lastSafePos.y, lastSafePos.z);
                    if (distSqToTarget <= 7.0 && yDiff <= 2.5 && isSafePearlLanding(level, landingBlock)) {
                        return distSqToTarget;
                    }
                    return -1.0;
                }

                Vec3 targetBody = new Vec3(targetCenter.x, targetCenter.y + 0.6, targetCenter.z);
                double distSqToTargetBody = distSqr(sample, targetBody);
                if (tick >= 3 && distSqToTargetBody <= 1.5 && isSafePearlLanding(level, sampleBlock)) {
                    return distSqToTargetBody;
                }

                lastSafePos = sample;
            }

            pos = new Vec3(pos.x + vx, pos.y + vy, pos.z + vz);
            vx *= 0.99;
            vy = vy * 0.99 - 0.03;
            vz *= 0.99;
        }

        return -1.0;
    }

    private static boolean isPassableForPearl(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.canBeReplaced();
    }

    private static boolean isSafePearlLanding(Level level, BlockPos feetPos) {
        BlockState feet = level.getBlockState(feetPos);
        BlockState head = level.getBlockState(feetPos.above());
        if (feet.is(Blocks.LAVA) || head.is(Blocks.LAVA)) return false;
        return isPassableForPearl(level, feetPos) && isPassableForPearl(level, feetPos.above());
    }

    private static void moveAroundObstacleToward(Minecraft client, LocalPlayer player, Level level, LivingEntity target) {
        if (--strafeTimer <= 0) {
            strafeTimer = 14;
            float[] rots = getRotationsTo(player, target.position());
            double leftRad = Math.toRadians(rots[0] - 45.0F);
            double rightRad = Math.toRadians(rots[0] + 45.0F);
            BlockPos leftCheck = toBlockPos(
                player.getX() - Math.sin(leftRad) * 2.0,
                player.getY() + 1.0,
                player.getZ() + Math.cos(leftRad) * 2.0
            );
            BlockPos rightCheck = toBlockPos(
                player.getX() - Math.sin(rightRad) * 2.0,
                player.getY() + 1.0,
                player.getZ() + Math.cos(rightRad) * 2.0
            );
            if (isPassableForPearl(level, leftCheck) && !isPassableForPearl(level, rightCheck)) {
                strafeDir = 1;
            } else if (isPassableForPearl(level, rightCheck) && !isPassableForPearl(level, leftCheck)) {
                strafeDir = -1;
            } else {
                strafeDir = -strafeDir;
            }
        }
        applyDirectionalMovement(client, player, target.position(), 1.0, strafeDir * 0.85);
    }

    // =========================================================
    // SILENT PACKET ROTATION HELPERS (Screen Never Moves)
    // =========================================================
    private static void useItemAtTargetSilent(Minecraft client, LocalPlayer player, Vec3 targetVec) {
        float[] rots = getRotationsTo(player, targetVec);
        useItemWithCustomRotationSilent(client, player, rots[0], rots[1]);
    }

    private static void useItemWithCustomRotationSilent(Minecraft client, LocalPlayer player, float targetYaw, float targetPitch) {
        if (client.gameMode == null) return;

        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();

        player.setYRot(targetYaw);
        player.setXRot(targetPitch);
        player.yHeadRot = targetYaw;
        player.yBodyRot = targetYaw;

        client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        player.swing(InteractionHand.MAIN_HAND);

        // Immediately restore camera yaw/pitch on the same tick so the screen does not move
        player.setYRot(savedYaw);
        player.setXRot(savedPitch);
    }

    private static float[] getRotationsTo(LocalPlayer player, Vec3 targetVec) {
        Vec3 eye = player.getEyePosition();
        double dx = targetVec.x - eye.x;
        double dy = targetVec.y - eye.y;
        double dz = targetVec.z - eye.z;
        double dist = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, dist)));
        if (pitch > 90.0F) pitch = 90.0F;
        if (pitch < -90.0F) pitch = -90.0F;
        return new float[]{wrapDegrees(yaw), pitch};
    }

    private static void faceCharacterOnly(LocalPlayer player, Vec3 targetVec) {
        float[] rots = getRotationsTo(player, targetVec);
        player.yBodyRot = rots[0];
        player.yHeadRot = rots[0];
    }

    // =========================================================
    // SMART CRYSTAL & ANCHOR HELPERS
    // =========================================================
    private static boolean trySafeAnchorWithObsidian(Minecraft client, LocalPlayer player, Level level, LivingEntity target) {
        int anchorSlot = findHotbarItem(player, Items.RESPAWN_ANCHOR);
        int glowstoneSlot = findHotbarItem(player, Items.GLOWSTONE);
        if (anchorSlot == -1 || glowstoneSlot == -1) return false;

        BlockPos existingAnchor = findNearbyBlock(level, target.blockPosition(), 2, Blocks.RESPAWN_ANCHOR);
        if (existingAnchor != null) {
            if (!hasObsidianShieldBetween(level, player.blockPosition(), existingAnchor)) {
                int obbySlot = findHotbarItem(player, Items.OBSIDIAN);
                if (obbySlot != -1) {
                    BlockPos shieldPos = findSafetyObsidianSpot(level, player, existingAnchor);
                    if (shieldPos != null) {
                        placeBlockAt(client, player, obbySlot, shieldPos);
                        return true;
                    }
                }
            }

            if (!anchorCharged) {
                interactWithBlock(client, player, glowstoneSlot, existingAnchor, Direction.UP);
                anchorCharged = true;
            } else {
                int safeSlot = findNonGlowstoneSlot(player);
                interactWithBlock(client, player, safeSlot, existingAnchor, Direction.UP);
                anchorCharged = false;
            }
            return true;
        }

        anchorCharged = false;
        BlockPos placePos = findAnchorPlaceSpot(level, player, target);
        if (placePos != null) {
            placeBlockAt(client, player, anchorSlot, placePos);
            return true;
        }
        return false;
    }

    private static boolean hasObsidianShieldBetween(Level level, BlockPos playerPos, BlockPos blastPos) {
        BlockPos mid = new BlockPos(
            (playerPos.getX() + blastPos.getX()) / 2,
            playerPos.getY(),
            (playerPos.getZ() + blastPos.getZ()) / 2
        );
        BlockState state = level.getBlockState(mid);
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK) || state.is(Blocks.CRYING_OBSIDIAN);
    }

    private static BlockPos findSafetyObsidianSpot(Level level, LocalPlayer player, BlockPos hazardPos) {
        BlockPos playerFeet = player.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (Direction dir : HORIZONTAL_DIRS) {
            BlockPos pos = playerFeet.relative(dir);
            if (!level.getBlockState(pos).canBeReplaced()) continue;
            if (!level.getEntitiesOfClass(Entity.class, blockBox(pos)).isEmpty()) continue;

            double d = pos.distSqr(hazardPos);
            if (d < bestDist) {
                bestDist = d;
                best = pos;
            }
        }
        return best;
    }

    private static EndCrystal findSafeCrystalToDetonate(Level level, LocalPlayer player, LivingEntity target) {
        List<EndCrystal> crystals = level.getEntitiesOfClass(
            EndCrystal.class,
            player.getBoundingBox().inflate(4.5),
            c -> c.isAlive()
                && c.distanceToSqr(target) <= 36.0
                && isCrystalSafeForPlayer(player, c.position())
        );
        return crystals.stream()
            .min(Comparator.comparingDouble(c -> c.distanceToSqr(target)))
            .orElse(null);
    }

    private static boolean isCrystalSafeForPlayer(LocalPlayer player, Vec3 crystalPos) {
        double distSq = player.distanceToSqr(crystalPos);
        float totalHp = player.getHealth() + player.getAbsorptionAmount();
        if (totalHp <= 8.0F && distSq < 9.0 && crystalPos.y >= player.getY() - 0.5) {
            return false;
        }
        return distSq >= 2.25 || crystalPos.y <= player.getY() + 0.5;
    }

    private static BlockPos findSmartCrystalBase(Level level, LocalPlayer player, LivingEntity target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int x = -2; x <= 2; x++) {
            for (int y = -1; y <= 0; y++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos pos = targetFeet.offset(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;

                    BlockPos crystalSpace = pos.above();
                    if (!level.getBlockState(crystalSpace).isAir()) continue;
                    if (player.distanceToSqr(centerOf(pos)) > 20.25) continue;

                    Vec3 crystalVec = bottomCenterOf(crystalSpace);
                    if (!isCrystalSafeForPlayer(player, crystalVec)) continue;

                    AABB box = new AABB(
                        crystalSpace.getX(), crystalSpace.getY(), crystalSpace.getZ(),
                        crystalSpace.getX() + 1.0, crystalSpace.getY() + 2.0, crystalSpace.getZ() + 1.0
                    );
                    if (!level.getEntitiesOfClass(Entity.class, box).isEmpty()) continue;

                    double enemyDistSq = target.distanceToSqr(crystalVec);
                    if (enemyDistSq < 1.2 || enemyDistSq > 16.0) continue;

                    double playerDistSq = player.distanceToSqr(crystalVec);
                    double score = enemyDistSq - (playerDistSq * 0.25);
                    if (score < bestScore) {
                        bestScore = score;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos findSmartObsidianSpot(Level level, LocalPlayer player, LivingEntity target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (Direction dir : HORIZONTAL_DIRS) {
            for (int step = 1; step <= 2; step++) {
                BlockPos base = targetFeet.relative(dir, step).below();
                if (!level.getBlockState(base).canBeReplaced()) continue;
                if (!level.getBlockState(base.above()).isAir()) continue;
                if (player.distanceToSqr(centerOf(base)) > 18.0) continue;

                if (!level.getEntitiesOfClass(Entity.class, blockBox(base)).isEmpty()) continue;

                Vec3 crystalVec = bottomCenterOf(base.above());
                if (!isCrystalSafeForPlayer(player, crystalVec)) continue;

                double enemyDist = target.distanceToSqr(crystalVec);
                double playerDist = player.distanceToSqr(crystalVec);
                if (playerDist < enemyDist) continue;

                if (enemyDist < bestScore) {
                    bestScore = enemyDist;
                    best = base;
                }
            }
        }
        return best;
    }

    private static boolean isEntityInHole(Level level, LivingEntity entity) {
        BlockPos feet = entity.blockPosition();
        int solidSides = 0;
        for (Direction dir : HORIZONTAL_DIRS) {
            BlockState state = level.getBlockState(feet.relative(dir));
            if (!state.canBeReplaced()) {
                solidSides++;
            }
        }
        return solidSides >= 3;
    }

    // =========================================================
    // TARGETING & INVENTORY HELPERS
    // =========================================================
    private static LivingEntity findTarget(LocalPlayer player, Level level) {
        List<LivingEntity> candidates = level.getEntitiesOfClass(
            LivingEntity.class,
            player.getBoundingBox().inflate(48.0),
            e -> {
                if (!e.isAlive() || e == player) return false;

                if (CombatMode.CURRENT == CombatMode.Mode.MACE) {
                    if (e instanceof Player p) return TargetSettings.macePlayersOnly && !p.isCreative() && !p.isSpectator();
                    if (e instanceof Mob) return TargetSettings.maceMobsOnly;
                    return false;
                }

                if (e instanceof Player p) return TargetSettings.players && !p.isCreative() && !p.isSpectator();
                if (e instanceof Mob) return TargetSettings.mobs;
                return false;
            }
        );

        return candidates.stream()
            .min(Comparator.comparingDouble(player::distanceToSqr))
            .orElse(null);
    }

    private static int findHotbarItem(LocalPlayer player, Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) return i;
        }
        return -1;
    }

    private static int findInventorySlot(LocalPlayer player, Item item) {
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getItem(i).is(item)) return i;
        }
        return -1;
    }

    private static int findNonGlowstoneSlot(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (!player.getInventory().getItem(i).is(Items.GLOWSTONE)) return i;
        }
        return 0;
    }

    private static int findSpearOrTridentSlot(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.TRIDENT)) return i;
            String id = stack.getItem().toString().toLowerCase();
            if (id.contains("spear")) return i;
        }
        return -1;
    }

    private static boolean isWearingElytra(LocalPlayer player) {
        return player.inventoryMenu.getSlot(6).getItem().is(Items.ELYTRA);
    }

    private static void forceCancelElytraAndEquipChestplate(Minecraft client, LocalPlayer player) {
        if (client.gameMode == null) return;
        swapChestArmor(client, player, false);

        if (isWearingElytra(player)) {
            client.gameMode.handleInventoryMouseClick(
                player.inventoryMenu.containerId,
                6,
                0,
                ClickType.QUICK_MOVE,
                player
            );
        }
    }

    private static void swapChestArmor(Minecraft client, LocalPlayer player, boolean equipElytra) {
        if (client.gameMode == null) return;
        int bestSlot = -1;

        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (equipElytra && stack.is(Items.ELYTRA)) {
                bestSlot = i;
                break;
            } else if (!equipElytra && isChestplate(stack)) {
                bestSlot = i;
                break;
            }
        }

        if (bestSlot == -1) return;

        if (bestSlot < 9) {
            client.gameMode.handleInventoryMouseClick(
                player.inventoryMenu.containerId,
                6,
                bestSlot,
                ClickType.SWAP,
                player
            );
        } else {
            client.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, bestSlot, 0, ClickType.PICKUP, player);
            client.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, 6, 0, ClickType.PICKUP, player);
            client.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, bestSlot, 0, ClickType.PICKUP, player);
        }
    }

    private static boolean isChestplate(ItemStack stack) {
        return stack.is(Items.NETHERITE_CHESTPLATE)
            || stack.is(Items.DIAMOND_CHESTPLATE)
            || stack.is(Items.IRON_CHESTPLATE)
            || stack.is(Items.GOLDEN_CHESTPLATE)
            || stack.is(Items.CHAINMAIL_CHESTPLATE)
            || stack.is(Items.LEATHER_CHESTPLATE);
    }

    private static void equipBestSword(LocalPlayer player) {
        Item[] swords = {
            Items.NETHERITE_SWORD,
            Items.DIAMOND_SWORD,
            Items.IRON_SWORD,
            Items.STONE_SWORD,
            Items.WOODEN_SWORD
        };
        for (Item sword : swords) {
            int slot = findHotbarItem(player, sword);
            if (slot != -1) {
                selectSlot(player, slot);
                return;
            }
        }
    }

    private static void selectSlot(LocalPlayer player, int slot) {
        if (slot < 0 || slot > 8) return;
        player.getInventory().setSelectedSlot(slot);
    }

    private static boolean isTargetInWeb(Level level, LivingEntity target) {
        BlockPos feet = target.blockPosition();
        return level.getBlockState(feet).is(Blocks.COBWEB)
            || level.getBlockState(feet.above()).is(Blocks.COBWEB);
    }

    private static BlockPos findNearbyBlock(Level level, BlockPos center, int radius, Block block) {
        for (int x = -radius; x <= radius; x++) {
            for (int y = -1; y <= 2; y++) {
                for (int z = -radius; z <= radius; z++) {
                    BlockPos pos = center.offset(x, y, z);
                    if (level.getBlockState(pos).is(block)) return pos;
                }
            }
        }
        return null;
    }

    private static BlockPos findAnchorPlaceSpot(Level level, LocalPlayer player, LivingEntity target) {
        BlockPos targetPos = target.blockPosition();
        for (Direction dir : HORIZONTAL_DIRS) {
            BlockPos pos = targetPos.relative(dir);
            if (level.getBlockState(pos).canBeReplaced() && player.distanceToSqr(centerOf(pos)) <= 18.0) {
                if (level.getEntitiesOfClass(Entity.class, blockBox(pos)).isEmpty()) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static void placeCrystalOnBase(Minecraft client, LocalPlayer player, int crystalSlot, BlockPos basePos) {
        if (client.gameMode == null) return;
        selectSlot(player, crystalSlot);
        Vec3 hitVec = new Vec3(basePos.getX() + 0.5, basePos.getY() + 1.0, basePos.getZ() + 0.5);
        faceCharacterOnly(player, hitVec);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, basePos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }

    private static void placeBlockAt(Minecraft client, LocalPlayer player, int slot, BlockPos pos) {
        interactWithBlock(client, player, slot, pos, Direction.UP);
    }

    private static void interactWithBlock(Minecraft client, LocalPlayer player, int slot, BlockPos pos, Direction face) {
        if (client.gameMode == null) return;
        selectSlot(player, slot);
        Vec3 hitVec = centerOf(pos);
        faceCharacterOnly(player, hitVec);
        BlockHitResult hit = new BlockHitResult(hitVec, face, pos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }

    private static void attackEntity(Minecraft client, LocalPlayer player, Entity target) {
        if (client.gameMode == null) return;
        faceCharacterOnly(player, target.getBoundingBox().getCenter());
        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND);
    }

    // =========================================================
    // GEOMETRY & MOVEMENT HELPERS (Screen Never Rotates)
    // =========================================================
    private static AABB blockBox(BlockPos pos) {
        return new AABB(
            pos.getX(), pos.getY(), pos.getZ(),
            pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0
        );
    }

    private static Vec3 centerOf(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private static Vec3 bottomCenterOf(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    private static BlockPos toBlockPos(double x, double y, double z) {
        return new BlockPos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    private static double distSqr(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        double dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    private static void moveDirectlyTowardInAir(Minecraft client, LocalPlayer player, LivingEntity target) {
        applyDirectionalMovement(client, player, target.position(), 1.0, 0.0);
    }

    private static void moveAggressiveToward(Minecraft client, LocalPlayer player, LivingEntity target, double stopDistance) {
        if (--strafeTimer <= 0) {
            strafeTimer = 10 + (int) (Math.random() * 10);
            strafeDir = -strafeDir;
        }
        double dist = player.distanceTo(target);
        double forwardIntent = dist > stopDistance ? 1.0 : 0.35;
        double strafeIntent = dist < 4.5 ? strafeDir * 0.65 : 0.0;
        applyDirectionalMovement(client, player, target.position(), forwardIntent, strafeIntent);
    }

    private static void moveAndDodge(Minecraft client, LocalPlayer player, LivingEntity target, double stopDistance) {
        if (--strafeTimer <= 0) {
            strafeTimer = 12 + (int) (Math.random() * 10);
            strafeDir = -strafeDir;
        }
        double dist = player.distanceTo(target);
        double forwardIntent = dist > stopDistance ? 1.0 : (dist < stopDistance - 0.7 ? -0.5 : 0.0);
        double strafeIntent = dist < 6.0 ? strafeDir * 0.8 : 0.0;
        applyDirectionalMovement(client, player, target.position(), forwardIntent, strafeIntent);
    }

    private static void moveAwayFromTarget(Minecraft client, LocalPlayer player, LivingEntity target) {
        applyDirectionalMovement(client, player, target.position(), -1.0, 0.0);
    }

    private static void applyDirectionalMovement(Minecraft client, LocalPlayer player, Vec3 targetPos, double forwardToTarget, double strafeAroundTarget) {
        faceCharacterOnly(player, targetPos);

        double dx = targetPos.x - player.getX();
        double dz = targetPos.z - player.getZ();
        double targetYaw = Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
        double diffRad = Math.toRadians(wrapDegrees(targetYaw - player.getYRot()));

        double forwardKey = forwardToTarget * Math.cos(diffRad) - strafeAroundTarget * Math.sin(diffRad);
        double leftKey = -forwardToTarget * Math.sin(diffRad) - strafeAroundTarget * Math.cos(diffRad);

        client.options.keyUp.setDown(forwardKey > 0.25);
        client.options.keyDown.setDown(forwardKey < -0.25);
        client.options.keyLeft.setDown(leftKey > 0.25);
        client.options.keyRight.setDown(leftKey < -0.25);
        client.options.keySprint.setDown(forwardKey > 0.25);
    }

    private static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    private static float wrapDegrees(float degrees) {
        return (float) wrapDegrees((double) degrees);
    }

    private static void stopMovement(Minecraft client) {
        if (client.options == null) return;
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keySprint.setDown(false);
        if (isEatingGap) {
            client.options.keyUse.setDown(false);
            isEatingGap = false;
        }
    }
            }
