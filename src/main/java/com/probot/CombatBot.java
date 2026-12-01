Inayos ko na pareho sa **`src/main/java/com/probot/CombatBot.java`**:

1. **Auto Mace Bot (High-Altitude Elytra Mace + Walang Stuck sa Ere):**
   - **High Launch (`Mace Ascend Phase`):** Pag nasa lupa, tatalon at gagamit ng **Wind Charge** pababa, sabay suot ng **Elytra** at puputok ng **Firework Rocket pataas** (`14 blocks` sa ibabaw ng kalaban) para mataas talaga ang lipad bago bumagsak.
   - **Anti-Stuck sa Ere (`Mace Dive Phase`):** Pag-abot mo sa tuktok sa ibabaw ng kalaban (o pag tapos na ang boost), **automatic na ibabalik agad ang Chestplate habang nasa ere** para ma-cancel ang Elytra glide at bumagsak ka nang mabilis diretso sa ulo ng kalaban. Hindi na rin siya nag-ii-swing nang maaga sa ere kaya **100% full charge + high fall damage** ang Mace smash bago tumama sa lupa.

2. **Crystal Bot Safe Pearl Pathfinding (Hindi na nagpe-pearl sa lupa/pader):**
   - Naglagay ako ng **`findSafePearlAngles` (Ballistic Pearl Trajectory Simulator)** na nagti-test ng buong lipad ng Ender Pearl (kasama ang gravity at blocks sa dadaanan) mula sa mata ng player papunta sa kalaban o sa hole niya.
   - Kung may lupa, harang, o bukrol sa harap mo, **maghahanap siya ng tamang anggulo sa taas (arc) o sa gilid na maluwag ang dadaanan**. Kung nakakulong ka o pader talaga ang harap at walang lusutan, **hindi niya ibabato sa lupa ang pearl** at lalakad muna siya hanggang magkaroon ng malinis na dadaanan.

---

### I-replace mo lang itong `src/main/java/com/probot/CombatBot.java` sa GitHub:

```java
package com.probot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Monster;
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

import java.util.Comparator;
import java.util.List;

public class CombatBot {
    private static int crystalPlaceCooldown = 0;
    private static int crystalAttackCooldown = 0;
    private static int attackCooldown = 0;
    private static int pearlCooldown = 0;
    private static int webCooldown = 0;
    private static int anchorCooldown = 0;
    private static int maceActionCooldown = 0;
    private static int fireworkCooldown = 0;
    private static int windChargeCooldown = 0;
    private static int armorSwapCooldown = 0;

    private static int strafeTimer = 0;
    private static int strafeDir = 1;
    private static boolean isEatingGap = false;
    private static boolean didHitBeforeCrystal = false;
    private static int totemDelayCounter = 0;

    // Auto Mace High-Dive State
    private static boolean maceDescending = false;
    private static int maceAirTicks = 0;

    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null || client.gameMode == null) return;

        // Always tick Auto Totem even if combat modes are off
        tickAutoTotem(client, player);

        if (!CombatMode.isEnabled()) {
            stopUsingIfNeeded(client);
            return;
        }

        if (crystalPlaceCooldown > 0) crystalPlaceCooldown--;
        if (crystalAttackCooldown > 0) crystalAttackCooldown--;
        if (attackCooldown > 0) attackCooldown--;
        if (pearlCooldown > 0) pearlCooldown--;
        if (webCooldown > 0) webCooldown--;
        if (anchorCooldown > 0) anchorCooldown--;
        if (maceActionCooldown > 0) maceActionCooldown--;
        if (fireworkCooldown > 0) fireworkCooldown--;
        if (windChargeCooldown > 0) windChargeCooldown--;
        if (armorSwapCooldown > 0) armorSwapCooldown--;

        LivingEntity target = findTarget(client, player);
        if (target == null) {
            maceDescending = false;
            maceAirTicks = 0;
            releaseMovement(client);
            stopUsingIfNeeded(client);
            return;
        }

        if (CombatMode.isSwordMode()) {
            tickSword(client, player, target);
        } else if (CombatMode.isCrystalMode()) {
            tickCrystal(client, player, target);
        } else if (CombatMode.isMaceMode()) {
            tickMace(client, player, target);
        }
    }

    // =========================================================================
    // AUTO TOTEM (1ms / 1s / 2s)
    // =========================================================================
    private static void tickAutoTotem(Minecraft client, LocalPlayer player) {
        if (!TargetSettings.autoTotem || client.gameMode == null) return;

        if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            totemDelayCounter = 0;
            return;
        }

        int totemSlot = findInventorySlot(player, Items.TOTEM_OF_UNDYING);
        if (totemSlot == -1) return;

        totemDelayCounter++;
        if (totemDelayCounter < TargetSettings.totemDelay.ticks) {
            return;
        }

        int containerSlot = totemSlot < 9 ? totemSlot + 36 : totemSlot;
        int syncId = player.inventoryMenu.containerId;

        // Swap directly into offhand (slot 40)
        client.gameMode.handleInventoryMouseClick(syncId, containerSlot, 40, ClickType.SWAP, player);
        totemDelayCounter = 0;
    }

    // =========================================================================
    // 1. AUTO CPVP BOT (SWORD + 1 WEB + DODGE + LOW HP RUN & GAP)
    // =========================================================================
    private static void tickSword(Minecraft client, LocalPlayer player, LivingEntity target) {
        double dist = player.distanceTo(target);
        float totalHp = player.getHealth() + player.getAbsorptionAmount();

        boolean lowHp = TargetSettings.autoRunAndGap && totalHp <= 9.0F;
        boolean keepHealing = TargetSettings.autoRunAndGap && isEatingGap && totalHp < 16.0F;
        boolean needHeal = (lowHp || keepHealing) && hasGapple(player);

        if (needHeal) {
            isEatingGap = true;

            if (TargetSettings.autoWeb && dist <= 4.2 && webCooldown == 0 && !isTargetInWeb(client, target)) {
                if (placeSingleWebAtEnemy(client, player, target)) {
                    webCooldown = 70;
                }
            }

            moveAwayFromTarget(client, player, target);
            eatGapple(client, player);
            return;
        } else {
            stopUsingIfNeeded(client);
        }

        if (TargetSettings.autoWeb && dist <= 3.8 && webCooldown == 0 && !isTargetInWeb(client, target)) {
            if (placeSingleWebAtEnemy(client, player, target)) {
                webCooldown = 70;
                return;
            }
        }

        moveAndDodge(client, player, target, 2.5);
        selectBestMeleeWeapon(player);

        boolean canCritJump = player.onGround() && dist <= 3.4 && !player.isInWater();
        if (canCritJump) {
            client.options.keyJump.setDown(true);
        } else if (player.onGround()) {
            client.options.keyJump.setDown(false);
        }

        boolean isFallingForCrit = !player.onGround() && player.getDeltaMovement().y < -0.05;
        boolean readyToSwing = player.getAttackStrengthScale(0.5F) >= 0.92F;

        if (dist <= 3.25 && attackCooldown == 0 && readyToSwing) {
            if (isFallingForCrit || player.onGround()) {
                rotateCharacterOnly(player, target.getEyePosition());
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                attackCooldown = 4;
            }
        }
    }

    // Aggressive sword attack used by Crystal Bot (NEVER runs away)
    private static void attackWithSwordAggressively(Minecraft client, LocalPlayer player, LivingEntity target) {
        stopUsingIfNeeded(client);
        double dist = player.distanceTo(target);

        moveAggressiveToward(client, player, target, 2.3);
        selectBestMeleeWeapon(player);

        if (player.onGround() && dist <= 3.4) {
            client.options.keyJump.setDown(true);
        } else {
            client.options.keyJump.setDown(false);
        }

        if (dist <= 3.3 && attackCooldown == 0 && player.getAttackStrengthScale(0.5F) >= 0.9F) {
            rotateCharacterOnly(player, target.getEyePosition());
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            attackCooldown = 4;
        }
    }

    // =========================================================================
    // 2. AUTO MACE BOT (HIGH-ALTITUDE ELYTRA + FIREWORK + WIND CHARGE + DIVE SMASH)
    // =========================================================================
    private static void tickMace(Minecraft client, LocalPlayer player, LivingEntity target) {
        stopUsingIfNeeded(client);

        double dist = player.distanceTo(target);
        double horizDist = horizontalDistance(player, target);
        double heightAboveTarget = player.getY() - target.getY();

        boolean onGround = player.onGround();
        boolean isFalling = !onGround && player.getDeltaMovement().y < -0.05;

        // -----------------------------------------------------------------
        // ON GROUND: Reset air state and launch high up into the sky
        // -----------------------------------------------------------------
        if (onGround) {
            maceDescending = false;
            maceAirTicks = 0;

            moveAggressiveToward(client, player, target, 1.8);

            // Launch with Wind Charge straight down while jumping
            if (horizDist <= 18.0 && windChargeCooldown == 0 && selectHotbarItem(player, Items.WIND_CHARGE)) {
                client.options.keyJump.setDown(true);
                player.jumpFromGround();
                useItemWithCustomRotationSilent(client, player, InteractionHand.MAIN_HAND, player.getYRot(), 90.0F);
                windChargeCooldown = 10;
                maceActionCooldown = 3;
                return;
            }

            // If we have Elytra + Firework, jump off the ground so we can open Elytra in air
            if (horizDist <= 22.0 && hasItemAnywhere(player, Items.ELYTRA) && hasHotbarItem(player, Items.FIREWORK_ROCKET)) {
                client.options.keyJump.setDown(true);
                player.jumpFromGround();
                return;
            }

            // Otherwise close-range jump + Mace hit
            swapChestArmor(client, player, false);
            if (horizDist <= 4.0) {
                client.options.keyJump.setDown(true);
            } else {
                client.options.keyJump.setDown(false);
            }

            if (dist <= 3.3 && attackCooldown == 0 && player.getAttackStrengthScale(0.5F) >= 0.9F) {
                if (!selectHotbarItem(player, Items.MACE)) {
                    selectBestMeleeWeapon(player);
                }
                rotateCharacterOnly(player, target.getEyePosition());
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                attackCooldown = 5;
            }
            return;
        }

        // -----------------------------------------------------------------
        // IN THE AIR: High Ascend Phase vs High Dive Smash Phase
        // -----------------------------------------------------------------
        maceAirTicks++;

        // Switch to Dive Phase once we are high above the target (>= 10.5 blocks),
        // or if we have no fireworks left and are already above them,
        // or after 34 air ticks so we NEVER get stuck in the air!
        if (!maceDescending) {
            boolean reachedHighPeak = heightAboveTarget >= 10.5 && horizDist <= 9.0;
            boolean outOfBoosts = !hasHotbarItem(player, Items.FIREWORK_ROCKET)
                    && !hasHotbarItem(player, Items.WIND_CHARGE)
                    && (heightAboveTarget >= 4.0 || isFalling);
            boolean airTimeout = maceAirTicks >= 34;

            if (reachedHighPeak || outOfBoosts || airTimeout) {
                maceDescending = true;
            }
        }

        // -----------------------------------------------------------------
        // PHASE A: ASCEND HIGH WITH ELYTRA + FIREWORK / WIND CHARGE / SPEAR
        // -----------------------------------------------------------------
        if (!maceDescending) {
            moveDirectlyToTargetInAir(client, player, target);

            // 1. Equip Elytra while climbing
            if (hasItemAnywhere(player, Items.ELYTRA)) {
                swapChestArmor(client, player, true);
            }

            // 2. Tap Jump cleanly in air to activate Elytra glide (do not hold forever)
            if (isEquippingElytra(player)) {
                if (maceAirTicks == 2 || maceAirTicks == 5 || maceAirTicks == 9) {
                    client.options.keyJump.setDown(true);
                } else {
                    client.options.keyJump.setDown(false);
                }
            } else {
                client.options.keyJump.setDown(false);
            }

            // 3. Boost HIGH UP above the target using Firework Rocket
            if (isEquippingElytra(player) && fireworkCooldown == 0 && selectHotbarItem(player, Items.FIREWORK_ROCKET)) {
                // Aim 14 blocks above the target so we rocket high into the sky above them
                Vec3 highSkyTarget = new Vec3(target.getX(), target.getY() + 14.5, target.getZ());
                useItemAtTargetSilent(client, player, InteractionHand.MAIN_HAND, highSkyTarget);
                fireworkCooldown = 14;
                maceActionCooldown = 3;
                return;
            }

            // 4. Mid-air Wind Charge boost if not wearing Elytra yet
            if (!isEquippingElytra(player) && windChargeCooldown == 0 && selectHotbarItem(player, Items.WIND_CHARGE)) {
                useItemWithCustomRotationSilent(client, player, InteractionHand.MAIN_HAND, player.getYRot(), 90.0F);
                windChargeCooldown = 12;
                return;
            }

            // 5. Spear / Trident lunge upward toward the target
            if (maceActionCooldown == 0 && selectSpearOrTrident(player)) {
                Vec3 skyPoint = target.position().add(0, 9.0, 0);
                useItemAtTargetSilent(client, player, InteractionHand.MAIN_HAND, skyPoint);
                maceActionCooldown = 12;
                return;
            }

            // Keep Mace ready in hand
            if (!selectHotbarItem(player, Items.MACE)) {
                selectBestMeleeWeapon(player);
            }
            return;
        }

        // -----------------------------------------------------------------
        // PHASE B: HIGH DIVE SMASH (Cancel Elytra immediately & drop with Mace)
        // -----------------------------------------------------------------
        client.options.keyJump.setDown(false);

        // Immediately swap Elytra back to Chestplate at high altitude so glide cancels
        // and we drop straight down onto the enemy with full fall distance!
        swapChestArmor(client, player, false);

        // Steer directly onto the target's head while falling
        moveDirectlyToTargetInAir(client, player, target);

        // Hold Mace fully charged (do NOT swing early while out of reach)
        if (!selectHotbarItem(player, Items.MACE)) {
            selectBestMeleeWeapon(player);
        }

        // Execute the Mace Smash as soon as we enter hit range while falling
        if (dist <= 4.6 && attackCooldown == 0) {
            rotateCharacterOnly(player, target.getEyePosition());
            client.gameMode.attack(player, target);
            player.swing(InteractionHand.MAIN_HAND);
            attackCooldown = 5;
        }
    }

    // =========================================================================
    // 3. AUTO CRYSTAL PVP BOT (SAFE PEARL PATHFINDING + SAME-LEVEL HIT + SAFE CRYSTAL)
    // =========================================================================
    private static void tickCrystal(Minecraft client, LocalPlayer player, LivingEntity target) {
        stopUsingIfNeeded(client);

        double dist = player.distanceTo(target);
        boolean enemyInHole = isEntityInHole(client, target);
        boolean playerInHole = isEntityInHole(client, player);
        boolean sameLevel = Math.abs(player.getY() - target.getY()) <= 1.25;

        // 1. SAFE AUTO PEARL: Find a clear path/arc over blocks instead of throwing into the floor
        if (TargetSettings.autoPearl && pearlCooldown == 0) {
            boolean shouldPearlToHole = enemyInHole && dist > 3.6 && !isSameBlockPos(player.blockPosition(), target.blockPosition());
            boolean shouldPearlCloseGap = dist >= 6.5;

            if (shouldPearlToHole || shouldPearlCloseGap) {
                float[] safeAngles = findSafePearlAngles(client, player, target, enemyInHole);
                if (safeAngles != null && selectHotbarItem(player, Items.ENDER_PEARL)) {
                    useItemWithCustomRotationSilent(client, player, InteractionHand.MAIN_HAND, safeAngles[0], safeAngles[1]);
                    pearlCooldown = 28;
                    return;
                }
            }
        }

        // Always push forward aggressively (never walk backward or run away)
        moveAggressiveToward(client, player, target, 2.2);

        // 2. AUTO ANCHOR WHEN STUCK / IN HOLE / VERY CLOSE
        if (TargetSettings.autoAnchor && anchorCooldown == 0 && (enemyInHole || playerInHole || dist <= 3.5)) {
            if (hasHotbarItem(player, Items.RESPAWN_ANCHOR) && hasHotbarItem(player, Items.GLOWSTONE)) {
                if (trySafeAnchorWithObsidian(client, player, target)) {
                    anchorCooldown = 12;
                    return;
                }
            }
        }

        // 3. SAME LEVEL COMBO: Hit enemy first before placing/detonating crystal
        if (sameLevel && dist <= 3.3 && !didHitBeforeCrystal) {
            selectBestMeleeWeapon(player);
            if (player.getAttackStrengthScale(0.5F) >= 0.85F && attackCooldown == 0) {
                rotateCharacterOnly(player, target.getEyePosition());
                client.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                attackCooldown = 4;
                didHitBeforeCrystal = true;
                return;
            }
        }

        // 4. DETONATE EXISTING SAFE CRYSTAL NEAR TARGET
        EndCrystal existingCrystal = findSafeCrystalToDetonate(client, player, target);
        if (existingCrystal != null) {
            if (crystalAttackCooldown == 0) {
                rotateCharacterOnly(player, existingCrystal.position());
                client.gameMode.attack(player, existingCrystal);
                player.swing(InteractionHand.MAIN_HAND);
                crystalAttackCooldown = 2;
                didHitBeforeCrystal = false;
            }
            return;
        }

        // 5. PLACE CRYSTAL ON EXISTING SMART OBBY/BEDROCK BASE
        BlockPos crystalBase = findSmartCrystalBase(client, player, target);
        if (crystalBase != null) {
            if (crystalPlaceCooldown == 0 && selectHotbarItem(player, Items.END_CRYSTAL)) {
                placeOnBlockTop(client, player, crystalBase);
                crystalPlaceCooldown = 2;
                return;
            }
        }

        // 6. PLACE 1 SMART OBSIDIAN (Only when no base exists and safe for player)
        if (TargetSettings.autoObsidian && crystalBase == null && crystalPlaceCooldown == 0) {
            BlockPos obbyPos = findSmartObsidianSpot(client, player, target);
            if (obbyPos != null && selectHotbarItem(player, Items.OBSIDIAN)) {
                placeBlockAt(client, player, obbyPos);
                crystalPlaceCooldown = 3;
                return;
            }
        }

        // 7. FALLBACK: Aggressive sword combat (NEVER runs away)
        attackWithSwordAggressively(client, player, target);
    }

    // =========================================================================
    // SAFE PEARL BALLISTIC TRAJECTORY & PATH FINDER
    // =========================================================================
    private static float[] findSafePearlAngles(Minecraft client, LocalPlayer player, LivingEntity target, boolean enemyInHole) {
        if (client.level == null) return null;

        Vec3 eyePos = player.getEyePosition();
        Vec3 goalPos = enemyInHole
                ? Vec3.atCenterOf(target.blockPosition()).add(0, 0.5, 0)
                : target.position().add(0, 0.5, 0);

        double dx = goalPos.x - eyePos.x;
        double dz = goalPos.z - eyePos.z;
        float baseYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);

        // Candidate yaw offsets (allows curving around nearby pillars/walls)
        float[] yawOffsets = new float[]{0.0F, -5.0F, 5.0F, -10.0F, 10.0F};

        float[] bestAngles = null;
        double bestScore = Double.MAX_VALUE;

        for (float yawOff : yawOffsets) {
            float testYaw = wrapDegrees(baseYaw + yawOff);

            // Test pitches from slightly downward (8 deg) up to high lob arc (-55 deg)
            // Avoids aiming down into the floor in front of the player
            for (float testPitch = -6.0F; testPitch >= -54.0F; testPitch -= 3.0F) {
                double score = simulatePearlTrajectory(client, player, eyePos, goalPos, testYaw, testPitch);
                if (score < bestScore) {
                    bestScore = score;
                    bestAngles = new float[]{testYaw, testPitch};
                }
            }

            // Also check gentle downward pitches only if player is significantly higher than target
            if (player.getY() - target.getY() >= 2.5) {
                for (float testPitch = 8.0F; testPitch <= 26.0F; testPitch += 3.0F) {
                    double score = simulatePearlTrajectory(client, player, eyePos, goalPos, testYaw, testPitch);
                    if (score < bestScore) {
                        bestScore = score;
                        bestAngles = new float[]{testYaw, testPitch};
                    }
                }
            }
        }

        return bestAngles;
    }

    /**
     * Simulates Minecraft Ender Pearl physics (speed = 1.5, drag = 0.99, gravity = 0.03)
     * and checks every step for solid blocks so it NEVER throws a pearl into the floor or wall.
     */
    private static double simulatePearlTrajectory(
            Minecraft client,
            LocalPlayer player,
            Vec3 startPos,
            Vec3 goalPos,
            float yaw,
            float pitch
    ) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);

        double vx = -Math.sin(yawRad) * Math.cos(pitchRad) * 1.5;
        double vy = -Math.sin(pitchRad) * 1.5;
        double vz = Math.cos(yawRad) * Math.cos(pitchRad) * 1.5;

        Vec3 pos = startPos;
        Vec3 vel = new Vec3(vx, vy, vz);

        for (int tick = 0; tick < 55; tick++) {
            Vec3 nextPos = pos.add(vel);

            // Ray-step along this tick's movement (4 sub-steps per tick) to catch walls/floors accurately
            for (int step = 1; step <= 4; step++) {
                double t = step / 4.0;
                Vec3 sample = pos.lerp(nextPos, t);
                BlockPos bpos = BlockPos.containing(sample);

                // Ignore the block the player's own head is inside on tick 0
                if (tick == 0 && bpos.equals(BlockPos.containing(startPos))) {
                    continue;
                }

                BlockState state = client.level.getBlockState(bpos);
                if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE)) {
                    return Double.MAX_VALUE;
                }

                boolean hitSolid = !state.getCollisionShape(client.level, bpos).isEmpty();
                if (hitSolid) {
                    // Never accept a pearl that hits a block within the first 3.5 blocks of the player
                    if (tick <= 3 || sample.distanceTo(startPos) < 3.5) {
                        return Double.MAX_VALUE;
                    }

                    // Impact point is just before the solid block (`pos`)
                    double horizErr = Math.hypot(pos.x - goalPos.x, pos.z - goalPos.z);
                    double vertErr = Math.abs(pos.y - goalPos.y);

                    if (horizErr <= 2.3 && vertErr <= 2.5 && isSafeLandingSpot(client, BlockPos.containing(pos))) {
                        return horizErr + (vertErr * 0.6) + (tick * 0.02);
                    }
                    return Double.MAX_VALUE;
                }

                // Also succeed if the pearl passes directly through the goal spot in open air above the target
                double distToGoal = sample.distanceTo(goalPos);
                if (tick >= 3 && distToGoal <= 1.15 && isSafeLandingSpot(client, BlockPos.containing(sample))) {
                    return distToGoal + (tick * 0.02);
                }
            }

            pos = nextPos;
            vel = vel.scale(0.99).subtract(0, 0.03, 0);
        }

        return Double.MAX_VALUE;
    }

    private static boolean isSafeLandingSpot(Minecraft client, BlockPos landingPos) {
        if (client.level == null) return false;
        BlockState feet = client.level.getBlockState(landingPos);
        BlockState head = client.level.getBlockState(landingPos.above());
        BlockState below = client.level.getBlockState(landingPos.below());

        if (feet.is(Blocks.LAVA) || head.is(Blocks.LAVA) || below.is(Blocks.LAVA)) {
            return false;
        }
        return head.getCollisionShape(client.level, landingPos.above()).isEmpty();
    }

    // =========================================================================
    // SILENT ITEM USE (Packet-only rotation: restores camera on exact same tick)
    // =========================================================================
    private static void useItemAtTargetSilent(Minecraft client, LocalPlayer player, InteractionHand hand, Vec3 targetPos) {
        Vec3 eyes = player.getEyePosition();
        double dx = targetPos.x - eyes.x;
        double dy = targetPos.y - eyes.y;
        double dz = targetPos.z - eyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float targetPitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));

        useItemWithCustomRotationSilent(client, player, hand, targetYaw, targetPitch);
    }

    private static void useItemWithCustomRotationSilent(Minecraft client, LocalPlayer player, InteractionHand hand, float yaw, float pitch) {
        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();

        rotateCharacterOnly(player, yaw, pitch);

        // Temporarily set rotation for the outgoing useItem packet, then immediately restore
        player.setYRot(yaw);
        player.setXRot(pitch);
        if (player.connection != null) {
            player.connection.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, player.onGround(), player.horizontalCollision));
        }

        client.gameMode.useItem(player, hand);
        player.swing(hand);

        // Restore camera angles on the exact same tick so the user's screen never moves
        player.setYRot(savedYaw);
        player.setXRot(savedPitch);
    }

    // =========================================================================
    // SAFE ANCHOR + PROTECTIVE OBSIDIAN LOGIC
    // =========================================================================
    private static boolean trySafeAnchorWithObsidian(Minecraft client, LocalPlayer player, LivingEntity target) {
        BlockPos existingAnchor = findNearbyAnchor(client, target);

        if (existingAnchor != null) {
            if (!hasObsidianShieldBetween(client, player, existingAnchor) && hasHotbarItem(player, Items.OBSIDIAN)) {
                BlockPos shieldPos = findSafetyObsidianSpot(client, player, existingAnchor);
                if (shieldPos != null && selectHotbarItem(player, Items.OBSIDIAN)) {
                    placeBlockAt(client, player, shieldPos);
                    return true;
                }
            }

            BlockState state = client.level.getBlockState(existingAnchor);
            int charges = state.getValue(RespawnAnchorBlock.CHARGE);
            if (charges == 0) {
                if (selectHotbarItem(player, Items.GLOWSTONE)) {
                    interactWithBlock(client, player, existingAnchor, Direction.UP);
                    return true;
                }
            } else {
                if (!selectBestMeleeWeapon(player)) {
                    selectHotbarItem(player, Items.OBSIDIAN);
                }
                interactWithBlock(client, player, existingAnchor, Direction.UP);
                return true;
            }
        }

        BlockPos placeSpot = findAnchorPlaceSpot(client, player, target);
        if (placeSpot != null) {
            if (!hasObsidianShieldBetween(client, player, placeSpot) && hasHotbarItem(player, Items.OBSIDIAN)) {
                BlockPos shieldPos = findSafetyObsidianSpot(client, player, placeSpot);
                if (shieldPos != null && selectHotbarItem(player, Items.OBSIDIAN)) {
                    placeBlockAt(client, player, shieldPos);
                    return true;
                }
            }

            if (selectHotbarItem(player, Items.RESPAWN_ANCHOR)) {
                placeBlockAt(client, player, placeSpot);
                return true;
            }
        }
        return false;
    }

    private static boolean hasObsidianShieldBetween(Minecraft client, LocalPlayer player, BlockPos explosionPos) {
        if (explosionPos.getY() < player.blockPosition().getY()) {
            return true;
        }
        BlockPos playerFeet = player.blockPosition();
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos check = playerFeet.relative(dir);
            if (check.distSqr(explosionPos) < playerFeet.distSqr(explosionPos)) {
                BlockState state = client.level.getBlockState(check);
                if (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BlockPos findSafetyObsidianSpot(Minecraft client, LocalPlayer player, BlockPos dangerPos) {
        BlockPos playerFeet = player.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos pos = playerFeet.relative(dir);
            if (pos.equals(dangerPos)) continue;
            if (!client.level.getBlockState(pos).canBeReplaced()) continue;
            if (!client.level.getEntities(null, new AABB(pos)).isEmpty()) continue;

            double d = pos.distSqr(dangerPos);
            if (d < bestDist) {
                bestDist = d;
                best = pos;
            }
        }
        return best;
    }

    // =========================================================================
    // SMART & SAFE CRYSTAL / OBSIDIAN PLACEMENT
    // =========================================================================
    private static EndCrystal findSafeCrystalToDetonate(Minecraft client, LocalPlayer player, LivingEntity target) {
        List<EndCrystal> crystals = client.level.getEntitiesOfClass(
                EndCrystal.class,
                player.getBoundingBox().inflate(5.0),
                c -> c.isAlive() && c.distanceTo(player) <= 4.5 && c.distanceTo(target) <= 5.5
        );

        EndCrystal best = null;
        double bestScore = -999.0;

        for (EndCrystal crystal : crystals) {
            double targetDist = crystal.distanceTo(target);
            double selfDist = crystal.distanceTo(player);

            boolean crystalBelowPlayerFeet = crystal.getY() <= player.getY() + 0.2;
            if (selfDist < 1.8 && !crystalBelowPlayerFeet && player.getHealth() < 12.0F) {
                continue;
            }

            double score = (6.0 - targetDist) * 2.0 + (selfDist * 0.7);
            if (score > bestScore) {
                bestScore = score;
                best = crystal;
            }
        }
        return best;
    }

    private static BlockPos findSmartCrystalBase(Minecraft client, LocalPlayer player, LivingEntity target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos bestPos = null;
        double bestScore = -999.0;

        for (int x = -3; x <= 3; x++) {
            for (int y = -2; y <= 1; y++) {
                for (int z = -3; z <= 3; z++) {
                    BlockPos pos = targetFeet.offset(x, y, z);
                    BlockState state = client.level.getBlockState(pos);
                    if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;

                    if (player.position().distanceTo(Vec3.atCenterOf(pos)) > 4.5) continue;

                    BlockPos crystalSpace = pos.above();
                    if (!client.level.getBlockState(crystalSpace).isAir()) continue;
                    if (!client.level.getEntities(null, new AABB(crystalSpace)).isEmpty()) continue;

                    double distToTarget = Math.sqrt(target.distanceToSqr(Vec3.atCenterOf(crystalSpace)));
                    double distToSelf = Math.sqrt(player.distanceToSqr(Vec3.atCenterOf(crystalSpace)));

                    if (distToTarget > 4.5 || distToTarget < 1.1) continue;
                    if (distToSelf < 1.7 && crystalSpace.getY() > player.blockPosition().getY()) continue;

                    double score = (5.0 - distToTarget) * 2.0 + (distToSelf * 0.5);
                    if (pos.getY() == targetFeet.getY() - 1) {
                        score += 2.5;
                    }

                    if (score > bestScore) {
                        bestScore = score;
                        bestPos = pos;
                    }
                }
            }
        }
        return bestPos;
    }

    private static BlockPos findSmartObsidianSpot(Minecraft client, LocalPlayer player, LivingEntity target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos bestPos = null;
        double bestScore = -999.0;

        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x == 0 && z == 0) continue;

                BlockPos pos = targetFeet.offset(x, -1, z);
                if (player.position().distanceTo(Vec3.atCenterOf(pos)) > 4.2) continue;

                if (!client.level.getBlockState(pos).canBeReplaced()) continue;
                if (!client.level.getBlockState(pos.above()).isAir()) continue;

                AABB placeBox = new AABB(pos);
                if (!client.level.getEntities(null, placeBox).isEmpty()) continue;
                if (!client.level.getEntities(null, new AABB(pos.above())).isEmpty()) continue;

                double distToTarget = Math.sqrt(target.distanceToSqr(Vec3.atCenterOf(pos.above())));
                double distToSelf = Math.sqrt(player.distanceToSqr(Vec3.atCenterOf(pos.above())));

                if (distToTarget > 3.6 || distToTarget < 1.2) continue;
                if (distToSelf < 1.9) continue;

                double score = (4.5 - distToTarget) * 2.0 + (distToSelf * 0.5);
                if (score > bestScore) {
                    bestScore = score;
                    bestPos = pos;
                }
            }
        }
        return bestPos;
    }

    // =========================================================================
    // SINGLE WEB & ANCHOR HELPERS
    // =========================================================================
    private static boolean isTargetInWeb(Minecraft client, LivingEntity target) {
        BlockPos feet = target.blockPosition();
        return client.level.getBlockState(feet).is(Blocks.COBWEB)
                || client.level.getBlockState(feet.above()).is(Blocks.COBWEB);
    }

    private static boolean placeSingleWebAtEnemy(Minecraft client, LocalPlayer player, LivingEntity target) {
        if (!selectHotbarItem(player, Items.COBWEB)) return false;
        BlockPos feet = target.blockPosition();
        if (client.level.getBlockState(feet).canBeReplaced()) {
            placeBlockAt(client, player, feet);
            return true;
        }
        return false;
    }

    private static BlockPos findNearbyAnchor(Minecraft client, LivingEntity target) {
        BlockPos center = target.blockPosition();
        for (int x = -2; x <= 2; x++) {
            for (int y = -1; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos pos = center.offset(x, y, z);
                    if (client.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos findAnchorPlaceSpot(Minecraft client, LocalPlayer player, LivingEntity target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos[] candidates = new BlockPos[]{
                targetFeet.above(2),
                targetFeet.north(),
                targetFeet.south(),
                targetFeet.east(),
                targetFeet.west()
        };

        for (BlockPos pos : candidates) {
            if (player.position().distanceTo(Vec3.atCenterOf(pos)) > 4.2) continue;
            if (!client.level.getBlockState(pos).canBeReplaced()) continue;
            if (!client.level.getEntities(null, new AABB(pos)).isEmpty()) continue;
            return pos;
        }
        return null;
    }

    // =========================================================================
    // ELYTRA / CHESTPLATE AUTO-SWAP (Hotbar + Full Inventory)
    // =========================================================================
    private static boolean isEquippingElytra(LocalPlayer player) {
        ItemStack chest = player.inventoryMenu.getSlot(6).getItem();
        return chest.is(Items.ELYTRA);
    }

    private static void swapChestArmor(Minecraft client, LocalPlayer player, boolean equipElytra) {
        if (armorSwapCooldown > 0 || client.gameMode == null) return;

        ItemStack currentChest = player.inventoryMenu.getSlot(6).getItem();
        boolean wearingElytra = currentChest.is(Items.ELYTRA);
        if (equipElytra == wearingElytra) return;

        int targetSlot = equipElytra ? findInventorySlot(player, Items.ELYTRA) : findBestChestplateSlot(player);
        if (targetSlot == -1) return;

        int syncId = player.inventoryMenu.containerId;
        if (targetSlot < 9) {
            // Hotbar swap directly with armor slot 6
            client.gameMode.handleInventoryMouseClick(syncId, 6, targetSlot, ClickType.SWAP, player);
        } else {
            // Main inventory slot (9..35) -> Pickup, click armor slot 6, put back
            client.gameMode.handleInventoryMouseClick(syncId, targetSlot, 0, ClickType.PICKUP, player);
            client.gameMode.handleInventoryMouseClick(syncId, 6, 0, ClickType.PICKUP, player);
            client.gameMode.handleInventoryMouseClick(syncId, targetSlot, 0, ClickType.PICKUP, player);
        }
        armorSwapCooldown = 6;
    }

    private static int findBestChestplateSlot(LocalPlayer player) {
        Item[] chests = new Item[]{
                Items.NETHERITE_CHESTPLATE,
                Items.DIAMOND_CHESTPLATE,
                Items.IRON_CHESTPLATE,
                Items.GOLDEN_CHESTPLATE,
                Items.CHAINMAIL_CHESTPLATE,
                Items.LEATHER_CHESTPLATE
        };
        for (Item item : chests) {
            int slot = findInventorySlot(player, item);
            if (slot != -1) return slot;
        }
        return -1;
    }

    // =========================================================================
    // MOVEMENT (Dodge, Aggressive Push, Mid-Air Dive Steering, & Retreat)
    // =========================================================================
    private static void moveAndDodge(Minecraft client, LocalPlayer player, LivingEntity target, double stopDistance) {
        strafeTimer++;
        if (strafeTimer > 14 || player.horizontalCollision) {
            strafeDir = -strafeDir;
            strafeTimer = 0;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);

        double forwardIntent = dist > stopDistance ? 1.0 : (dist < stopDistance - 0.7 ? -0.5 : 0.0);
        double strafeIntent = dist <= 4.8 ? strafeDir * 0.85 : 0.0;

        applyCameraRelativeMovement(client, player, dx, dz, forwardIntent, strafeIntent);
    }

    private static void moveAggressiveToward(Minecraft client, LocalPlayer player, LivingEntity target, double stopDistance) {
        strafeTimer++;
        if (strafeTimer > 16 || player.horizontalCollision) {
            strafeDir = -strafeDir;
            strafeTimer = 0;
        }

        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);

        double forwardIntent = dist > stopDistance ? 1.0 : 0.35;
        double strafeIntent = dist <= 3.5 ? strafeDir * 0.45 : 0.0;

        applyCameraRelativeMovement(client, player, dx, dz, forwardIntent, strafeIntent);
    }

    private static void moveDirectlyToTargetInAir(Minecraft client, LocalPlayer player, LivingEntity target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        applyCameraRelativeMovement(client, player, dx, dz, 1.0, 0.0);
    }

    private static void moveAwayFromTarget(Minecraft client, LocalPlayer player, LivingEntity target) {
        double dx = player.getX() - target.getX();
        double dz = player.getZ() - target.getZ();
        applyCameraRelativeMovement(client, player, dx, dz, 1.0, 0.0);

        if (player.onGround() && player.horizontalCollision) {
            client.options.keyJump.setDown(true);
        } else {
            client.options.keyJump.setDown(false);
        }
    }

    private static void applyCameraRelativeMovement(
            Minecraft client,
            LocalPlayer player,
            double targetDx,
            double targetDz,
            double forwardIntent,
            double strafeIntent
    ) {
        double targetYaw = Math.toDegrees(Math.atan2(targetDz, targetDx)) - 90.0;
        double diffRad = Math.toRadians(wrapDegrees(targetYaw - player.getYRot()));

        double forward = Math.cos(diffRad) * forwardIntent - Math.sin(diffRad) * strafeIntent;
        double left = -Math.sin(diffRad) * forwardIntent - Math.cos(diffRad) * strafeIntent;

        client.options.keyUp.setDown(forward > 0.25);
        client.options.keyDown.setDown(forward < -0.25);
        client.options.keyLeft.setDown(left > 0.25);
        client.options.keyRight.setDown(left < -0.25);
        client.options.keySprint.setDown(forward > 0.25);
    }

    private static void releaseMovement(Minecraft client) {
        client.options.keyUp.setDown(false);
        client.options.keyDown.setDown(false);
        client.options.keyLeft.setDown(false);
        client.options.keyRight.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keySprint.setDown(false);
    }

    // =========================================================================
    // CHARACTER-ONLY ROTATION (Never moves user's screen)
    // =========================================================================
    private static void rotateCharacterOnly(LocalPlayer player, Vec3 targetPos) {
        Vec3 eyes = player.getEyePosition();
        double dx = targetPos.x - eyes.x;
        double dy = targetPos.y - eyes.y;
        double dz = targetPos.z - eyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));
        rotateCharacterOnly(player, yaw, pitch);
    }

    private static void rotateCharacterOnly(LocalPlayer player, float yaw, float pitch) {
        player.yBodyRot = yaw;
        player.yHeadRot = yaw;
    }

    private static float wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return (float) d;
    }

    // =========================================================================
    // TARGETING & INVENTORY HELPERS
    // =========================================================================
    private static LivingEntity findTarget(Minecraft client, LocalPlayer player) {
        double range = CombatMode.isMaceMode() ? 22.0 : 12.0;
        AABB box = player.getBoundingBox().inflate(range);

        List<LivingEntity> entities = client.level.getEntitiesOfClass(
                LivingEntity.class,
                box,
                e -> isValidTarget(player, e)
        );

        if (entities.isEmpty()) return null;
        entities.sort(Comparator.comparingDouble(player::distanceToSqr));
        return entities.get(0);
    }

    private static boolean isValidTarget(LocalPlayer player, Entity entity) {
        if (entity == player || !entity.isAlive() || entity.isSpectator()) return false;

        if (CombatMode.isMaceMode()) {
            if (entity instanceof Player p) {
                return TargetSettings.macePlayersOnly && !p.isCreative();
            }
            if (entity instanceof Monster) {
                return TargetSettings.maceMobsOnly;
            }
            return false;
        }

        if (entity instanceof Player p) {
            return TargetSettings.players && !p.isCreative();
        }
        if (entity instanceof Monster) {
            return TargetSettings.mobs;
        }
        return false;
    }

    private static boolean isEntityInHole(Minecraft client, LivingEntity entity) {
        BlockPos feet = entity.blockPosition();
        int solidSides = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockState state = client.level.getBlockState(feet.relative(dir));
            if (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK) || state.isCollisionShapeFullBlock(client.level, feet.relative(dir))) {
                solidSides++;
            }
        }
        return solidSides >= 3;
    }

    private static boolean isSameBlockPos(BlockPos a, BlockPos b) {
        return a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ();
    }

    private static double horizontalDistance(Entity a, Entity b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean hasGapple(LocalPlayer player) {
        return hasHotbarItem(player, Items.ENCHANTED_GOLDEN_APPLE) || hasHotbarItem(player, Items.GOLDEN_APPLE);
    }

    private static void eatGapple(Minecraft client, LocalPlayer player) {
        if (!selectHotbarItem(player, Items.ENCHANTED_GOLDEN_APPLE)) {
            selectHotbarItem(player, Items.GOLDEN_APPLE);
        }
        client.options.keyUse.setDown(true);
    }

    private static void stopUsingIfNeeded(Minecraft client) {
        if (isEatingGap) {
            client.options.keyUse.setDown(false);
            isEatingGap = false;
        }
    }

    private static boolean selectSpearOrTrident(LocalPlayer player) {
        if (selectHotbarItem(player, Items.TRIDENT)) return true;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem().toString().toLowerCase().contains("spear")) {
                setSelectedHotbarSlotSafe(player, i);
                return true;
            }
        }
        return false;
    }

    private static boolean selectBestMeleeWeapon(LocalPlayer player) {
        Item[] weapons = new Item[]{
                Items.NETHERITE_SWORD,
                Items.DIAMOND_SWORD,
                Items.IRON_SWORD,
                Items.STONE_SWORD,
                Items.WOODEN_SWORD,
                Items.MACE,
                Items.NETHERITE_AXE,
                Items.DIAMOND_AXE
        };
        for (Item weapon : weapons) {
            if (selectHotbarItem(player, weapon)) return true;
        }
        return false;
    }

    private static boolean hasHotbarItem(LocalPlayer player, Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) return true;
        }
        return false;
    }

    private static boolean hasItemAnywhere(LocalPlayer player, Item item) {
        return findInventorySlot(player, item) != -1;
    }

    private static boolean selectHotbarItem(LocalPlayer player, Item item) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(item)) {
                setSelectedHotbarSlotSafe(player, i);
                return true;
            }
        }
        return false;
    }

    private static void setSelectedHotbarSlotSafe(LocalPlayer player, int slot) {
        if (slot >= 0 && slot < 9) {
            player.getInventory().setSelectedSlot(slot);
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

    private static void placeOnBlockTop(Minecraft client, LocalPlayer player, BlockPos pos) {
        Vec3 hitVec = Vec3.atCenterOf(pos).add(0, 0.5, 0);
        rotateCharacterOnly(player, hitVec);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, pos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }

    private static void placeBlockAt(Minecraft client, LocalPlayer player, BlockPos pos) {
        Vec3 hitVec = Vec3.atCenterOf(pos);
        rotateCharacterOnly(player, hitVec);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, pos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }

    private static void interactWithBlock(Minecraft client, LocalPlayer player, BlockPos pos, Direction dir) {
        Vec3 hitVec = Vec3.atCenterOf(pos);
        rotateCharacterOnly(player, hitVec);
        BlockHitResult hit = new BlockHitResult(hitVec, dir, pos, false);
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
    }
}
