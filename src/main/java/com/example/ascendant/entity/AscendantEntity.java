package com.example.ascendant.entity;

import net.minecraft.ChatFormatting;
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

    private static final int PHASE_CHANGE_TICKS = 100;
    private static final int FINAL_DEATH_TICKS = 100;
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
            if (t >= FINAL_DEATH_TICKS) {
                allowRemoval = true;
                allowDeath = true;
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
