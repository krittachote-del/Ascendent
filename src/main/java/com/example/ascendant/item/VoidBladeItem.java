package com.example.ascendant.item;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.Item;

/**
 * The Void Blade. Every hit erases its target, whatever it is. Players are the one exception,
 * so that a stray hit in multiplayer cannot kill someone.
 */
public class VoidBladeItem extends SwordItem {

    public VoidBladeItem(Item.Properties properties) {
        super(Tiers.NETHERITE, 3, -2.4F, properties);
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        erase(target);
        return true;
    }

    /** Removes an entity by every route in turn. Each step only runs if the one before did not work. */
    public static void erase(Entity e) {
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
}
