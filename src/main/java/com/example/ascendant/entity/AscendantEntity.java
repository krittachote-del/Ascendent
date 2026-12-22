package com.example.ascendant.entity;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.MoveTowardsTargetGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;

/**
 * Ascendant, stage 1: two phases.
 * Phase 1 cannot be hurt by ordinary damage. /kill, discard or remove start the phase change instead.
 * Phase 2 can be hurt, and only its real death ends it.
 */
public class AscendantEntity extends Monster {

    /** Current phase, 1 or 2. */
    public static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(AscendantEntity.class, EntityDataSerializers.INT);
    /** Ticks into a death sequence, or 0 when none is playing. */
    public static final EntityDataAccessor<Integer> DEATH_T =
            SynchedEntityData.defineId(AscendantEntity.class, EntityDataSerializers.INT);
    /** 1 for the phase change, 2 for the final death. */
    public static final EntityDataAccessor<Integer> DEATH_KIND =
            SynchedEntityData.defineId(AscendantEntity.class, EntityDataSerializers.INT);
    /** Ticks left of the infinity flash shown when phase 1 is hit. */
    public static final EntityDataAccessor<Integer> FLASH =
            SynchedEntityData.defineId(AscendantEntity.class, EntityDataSerializers.INT);
    /** Size in percent: 100 is normal, larger during the cinematic. */
    public static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(AscendantEntity.class, EntityDataSerializers.INT);

    private static final int PHASE_CHANGE_TICKS = 100;
    private static final int FINAL_DEATH_TICKS = 140;
    private static final int INVULN_AFTER_CHANGE = 100;
    private static final double TELEPORT_LIMIT = 30_000_000.0D;
    private static final String GLYPHS = "#%&$@*?!^~";
    private static final String[] LINES = {
            "You cannot erase what was never written.",
            "Look at me.",
            "I was never a monster.",
            "Remember the sky."};

    private final Level spawnLevel;
    private final ServerBossEvent bossEvent = new ServerBossEvent(
            Component.literal("INFINITY").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD),
            BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarOverlay.NOTCHED_20);

    private int invulnTicks = 0;
    private int speechCooldown = 0;
    private boolean allowRemoval = false;
    private boolean allowDeath = false;
    private boolean announced = false;
    private int abilityCd = 200;
    private int airTicks = -1;
    private int worldEndTicks = -1;
    private boolean worldEndUsed = false;
    private Difficulty savedDifficulty = null;
    private Marker camera = null;
    private BlockPos blockOrigin = null;
    private int blockIdx = -1;

    public AscendantEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.spawnLevel = level;
        this.moveControl = new FlyingMoveControl(this, 10, true);
        this.navigation = new FlyingPathNavigation(this, level);
        this.xpReward = 0;
        this.setNoGravity(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 1000.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.45D)
                .add(Attributes.FLYING_SPEED, 0.6D)
                .add(Attributes.FOLLOW_RANGE, 64.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(PHASE, 1);
        this.entityData.define(DEATH_T, 0);
        this.entityData.define(DEATH_KIND, 0);
        this.entityData.define(FLASH, 0);
        this.entityData.define(SIZE, 100);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new MoveTowardsTargetGoal(this, 0.8D, 40.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    public int phase() {
        return this.entityData.get(PHASE);
    }

    @Override
    public void checkDespawn() {
        // never despawns
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    public boolean shouldDespawnInPeaceful() {
        return false;
    }

    // ---------------------------------------------------------------
    // Damage: phase 1 is immune to ordinary damage, but /kill starts the phase change
    // ---------------------------------------------------------------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.entityData.get(DEATH_T) > 0) {
            return false;
        }
        boolean lethal = amount >= Float.MAX_VALUE * 0.5F;
        if (phase() == 1) {
            if (lethal) {
                beginPhaseChange();
            } else {
                flash();
            }
            return false;
        }
        if (invulnTicks > 0) {
            return false;
        }
        return super.hurt(source, amount);
    }

    /** Phase 1 keeps its health full. Phase 2 takes damage normally. */
    @Override
    public void setHealth(float health) {
        if (phase() == 1 || this.entityData.get(DEATH_KIND) == 1) {
            super.setHealth(this.getMaxHealth());
        } else if (this.entityData.get(DEATH_KIND) == 2) {
            super.setHealth(1.0F);
        } else {
            super.setHealth(health);
        }
    }

    /** Removal in phase 1 starts the phase change. In phase 2 only the real death may remove it. */
    @Override
    public void remove(Entity.RemovalReason reason) {
        if ((reason == Entity.RemovalReason.KILLED || reason == Entity.RemovalReason.DISCARDED) && !allowRemoval) {
            if (phase() == 1) {
                beginPhaseChange();
            } else if (!worldEndUsed && worldEndTicks < 0 && this.entityData.get(DEATH_T) == 0) {
                startWorldEnd();
            }
            return;
        }
        super.remove(reason);
    }

    /** Death starts a sequence. Only the sequence's end is allowed to finish the death. */
    @Override
    public void die(DamageSource source) {
        if (!allowDeath) {
            if (phase() == 1) {
                beginPhaseChange();
            } else {
                beginFinalDeath();
            }
            return;
        }
        super.die(source);
    }

    @Override
    public void setPos(double x, double y, double z) {
        if (Math.abs(x) > TELEPORT_LIMIT || Math.abs(z) > TELEPORT_LIMIT) {
            return;
        }
        super.setPos(x, y, z);
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Phase", phase());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(PHASE, Math.max(1, tag.getInt("Phase")));
    }

    // ---------------------------------------------------------------
    // Sequences
    // ---------------------------------------------------------------

    private void flash() {
        if (this.entityData.get(FLASH) == 0) {
            this.entityData.set(FLASH, 10);
            say("Infinity.");
        }
    }

    private void beginPhaseChange() {
        if (this.entityData.get(DEATH_T) > 0) {
            return;
        }
        this.entityData.set(DEATH_KIND, 1);
        this.entityData.set(DEATH_T, 1);
        title("IS DEATH??", "", ChatFormatting.WHITE, 10, 40, 20);
    }

    private void beginFinalDeath() {
        if (this.entityData.get(DEATH_T) > 0) {
            return;
        }
        this.entityData.set(DEATH_KIND, 2);
        this.entityData.set(DEATH_T, 1);
        super.setHealth(1.0F);
        say("OH NO");
    }

    /** Runs every tick while a death sequence is playing. */
    private void deathSequence(ServerLevel server, int t) {
        if (this.entityData.get(DEATH_KIND) == 1) {
            if (t == 60) {
                title("NO!!!!", "", ChatFormatting.RED, 0, 40, 20);
            }
            if (t >= PHASE_CHANGE_TICKS) {
                finishPhaseChange(server);
                return;
            }
        } else {
            if (t == 30) {
                title("THE END IS COMING", "", ChatFormatting.DARK_RED, 10, 60, 30);
            }
            if (t == 60) {
                title("TO BE CONTINUE", "", ChatFormatting.WHITE, 10, 40, 20);
            }
            if (t == 110) {
                title("END", "", ChatFormatting.DARK_GRAY, 10, 30, 20);
            }
            ensureCamera(server);
            moveCamera(server, 8.0D, 5.0D + 0.4D * t);
            if (t >= FINAL_DEATH_TICKS) {
                allowRemoval = true;
                allowDeath = true;
                clearCamera(server);
                this.entityData.set(DEATH_T, 0);
                this.die(this.damageSources().mobAttack(this));
                return;
            }
        }
        this.entityData.set(DEATH_T, t + 1);
    }

    private void finishPhaseChange(ServerLevel server) {
        this.entityData.set(DEATH_T, 0);
        this.entityData.set(DEATH_KIND, 0);
        this.entityData.set(PHASE, 2);
        super.setHealth(this.getMaxHealth());
        this.invulnTicks = INVULN_AFTER_CHANGE;
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 3.0D, getZ(), 2, 1.0D, 1.0D, 1.0D, 0.0D);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.5F);
    }

    // ---------------------------------------------------------------
    // Behaviour
    // ---------------------------------------------------------------

    @Override
    public void aiStep() {
        super.aiStep();
        if (!(this.spawnLevel instanceof ServerLevel server)) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            this.bossEvent.addPlayer(player);
        }
        if (!announced) {
            announced = true;
            say("Ascendant is here.");
        }

        int dt = this.entityData.get(DEATH_T);
        if (dt > 0) {
            deathSequence(server, dt);
            updateBar(server);
            return;
        }

        if (invulnTicks > 0) {
            invulnTicks--;
        }
        int flash = this.entityData.get(FLASH);
        if (flash > 0) {
            this.entityData.set(FLASH, flash - 1);
        }
        updateBar(server);

        if (phase() == 2) {
            if (worldEndTicks >= 0) {
                worldEndTick(server);
                return;
            }
            if (airTicks >= 0) {
                airTicks++;
                if (airTicks == 20) {
                    airPunch(server);
                }
                if (airTicks >= 30) {
                    airTicks = -1;
                    abilityCd = 200;
                }
                return;
            }
            if (abilityCd > 0) {
                abilityCd--;
            } else if (this.getTarget() != null) {
                airTicks = 0;
                say("Feel the void.");
            }
            if (speechCooldown > 0) {
                speechCooldown--;
            } else {
                say(LINES[this.random.nextInt(LINES.length)]);
                speechCooldown = 200;
            }
            LivingEntity target = this.getTarget();
            if (target != null && target.isAlive() && this.tickCount % 80 == 0) {
                var bolt = EntityType.LIGHTNING_BOLT.create(server);
                if (bolt != null) {
                    bolt.moveTo(target.getX(), target.getY(), target.getZ());
                    server.addFreshEntity(bolt);
                }
            }
        }
    }

    /** Phase 1: the name flashes INFINITY. Phase 2: the name is unreadable and flips black and white. */
    private void updateBar(ServerLevel server) {
        if (this.tickCount % 4 != 0) {
            return;
        }
        boolean on = (this.tickCount / 4) % 2 == 0;
        if (phase() == 1) {
            this.bossEvent.setName(Component.literal("INFINITY")
                    .withStyle(on ? ChatFormatting.WHITE : ChatFormatting.RED, ChatFormatting.BOLD));
            this.bossEvent.setColor(BossEvent.BossBarColor.WHITE);
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                sb.append(GLYPHS.charAt(this.random.nextInt(GLYPHS.length())));
            }
            this.bossEvent.setName(Component.literal(sb.toString())
                    .withStyle(on ? ChatFormatting.BLACK : ChatFormatting.WHITE, ChatFormatting.BOLD));
            this.bossEvent.setColor(on ? BossEvent.BossBarColor.WHITE : BossEvent.BossBarColor.PURPLE);
            this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
        }
        if (phase() == 1) {
            this.bossEvent.setProgress(1.0F);
        }
    }

    private static void eraseEntity(Entity e) {
        if (e instanceof Player) {
            return;
        }
        if (e instanceof LivingEntity living) {
            living.hurt(living.damageSources().generic(), Float.MAX_VALUE);
        }
        e.discard();
        if (!e.isRemoved()) {
            e.setRemoved(Entity.RemovalReason.DISCARDED);
        }
        if (!e.isRemoved()) {
            e.remove(Entity.RemovalReason.KILLED);
        }
        if (!e.isRemoved()) {
            e.setPos(e.getX(), -10_000.0D, e.getZ());
            e.discard();
        }
    }

    /** Air punch: every mob within 40 blocks takes infinite damage and is erased. Players are spared. */
    private void airPunch(ServerLevel server) {
        AABB box = this.getBoundingBox().inflate(40.0D);
        for (LivingEntity l : server.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != this && !(e instanceof Player) && e.isAlive())) {
            eraseEntity(l);
        }
        say("The world cracks open.");
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.4F);
    }

    /** Puts a camera marker in front of Ascendant, so players see the scene from there. */
    private void ensureCamera(ServerLevel server) {
        if (camera != null) {
            return;
        }
        camera = EntityType.MARKER.create(server);
        if (camera == null) {
            return;
        }
        camera.moveTo(getX(), getY() + 5.0D, getZ() - 14.0D, 0.0F, 0.0F);
        server.addFreshEntity(camera);
        for (ServerPlayer player : server.players()) {
            player.setCamera(camera);
        }
    }

    /** Moves the camera to a point at the given distance in front and height above the boss, looking at it. */
    private void moveCamera(ServerLevel server, double dist, double height) {
        if (camera == null) {
            return;
        }
        double cx = getX();
        double cy = getY() + 4.5D;
        double cz = getZ();
        double camX = cx;
        double camY = cy + height;
        double camZ = cz - dist;
        double dx = cx - camX;
        double dy = cy - camY;
        double dz = cz - camZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        camera.moveTo(camX, camY, camZ, yaw, pitch);
    }

    private void clearCamera(ServerLevel server) {
        for (ServerPlayer player : server.players()) {
            player.setCamera(player);
        }
        if (camera != null) {
            camera.discard();
            camera = null;
        }
    }

    /** The world-end sequence: peaceful mode, a slow zoom, then every mob in 128 blocks is erased. */
    private void startWorldEnd() {
        if (!(this.spawnLevel instanceof ServerLevel server)) {
            return;
        }
        worldEndUsed = true;
        worldEndTicks = 0;
        savedDifficulty = server.getDifficulty();
        server.getServer().setDifficulty(Difficulty.PEACEFUL, true);
        ensureCamera(server);
        title("THE WORLD IS END", "", ChatFormatting.WHITE, 10, 100, 30);
    }

    private void placeCamera(ServerLevel server, double dist, double height, double lookHeight) {
        if (camera == null) {
            return;
        }
        double cx = getX();
        double cy = getY();
        double cz = getZ();
        double camX = cx;
        double camY = cy + height;
        double camZ = cz - dist;
        double dx = cx - camX;
        double dy = (cy + lookHeight) - camY;
        double dz = cz - camZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        camera.moveTo(camX, camY, camZ, yaw, pitch);
    }

    /** Erases blocks in a 81-block cube around the boss, a few thousand per tick. */
    private void drainBlocks(ServerLevel server) {
        if (blockIdx < 0 || blockOrigin == null) {
            return;
        }
        int size = 81;
        int total = size * size * size;
        for (int n = 0; n < 3000 && blockIdx < total; n++, blockIdx++) {
            int i = blockIdx;
            BlockPos pos = blockOrigin.offset(i % size - 40, i / (size * size) - 40, (i / size) % size - 40);
            if (!server.isLoaded(pos)) {
                continue;
            }
            if (!server.getBlockState(pos).isAir()) {
                server.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        if (blockIdx >= total) {
            blockIdx = -1;
        }
    }

    /**
     * The cinematic: the camera pulls out into space, the boss grows larger than the world,
     * the area around it is destroyed, then the camera returns and the boss shrinks back.
     */
    private void worldEndTick(ServerLevel server) {
        worldEndTicks++;
        int t = worldEndTicks;
        if (t <= 60) {
            double p = t / 60.0D;
            double e = p * p * (3.0D - 2.0D * p);
            placeCamera(server, 14.0D + 90.0D * e, 5.0D + 160.0D * e, 4.5D + 40.0D * e);
            this.entityData.set(SIZE, (int) (100 + 2900 * e));
        } else if (t <= 250) {
            placeCamera(server, 104.0D, 165.0D, 70.0D);
        } else {
            double p = Math.min(1.0D, (t - 250) / 50.0D);
            double e = p * p * (3.0D - 2.0D * p);
            placeCamera(server, 104.0D - 90.0D * e, 165.0D - 160.0D * e, 70.0D - 65.5D * e);
            this.entityData.set(SIZE, (int) (3000 - 2900 * e));
        }
        if (t == 60) {
            for (Entity e : server.getEntitiesOfClass(Entity.class, this.getBoundingBox().inflate(128.0D),
                    e2 -> e2 != this && e2 != camera && !(e2 instanceof Player) && !e2.isRemoved())) {
                eraseEntity(e);
            }
            blockOrigin = this.blockPosition();
            blockIdx = 0;
            server.playSound(null, getX(), getY(), getZ(), SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 6.0F, 0.5F);
        }
        drainBlocks(server);
        if (t >= 300) {
            worldEndTicks = -1;
            if (savedDifficulty != null) {
                server.getServer().setDifficulty(savedDifficulty, true);
                savedDifficulty = null;
            }
            this.entityData.set(SIZE, 100);
            clearCamera(server);
        }
    }

    private void say(String line) {
        if (!(this.spawnLevel instanceof ServerLevel server)) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            player.sendSystemMessage(Component.literal("[ASCENDANT] " + line));
        }
    }

    private void title(String main, String sub, ChatFormatting color, int fadeIn, int stay, int fadeOut) {
        if (!(this.spawnLevel instanceof ServerLevel server)) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
            player.connection.send(new ClientboundSetTitleTextPacket(
                    Component.literal(main).withStyle(color, ChatFormatting.BOLD)));
            if (!sub.isEmpty()) {
                player.connection.send(new ClientboundSetSubtitleTextPacket(
                        Component.literal(sub).withStyle(ChatFormatting.GRAY)));
            }
        }
    }
}
