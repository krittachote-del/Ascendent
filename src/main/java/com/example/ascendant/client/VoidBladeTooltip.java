package com.example.ascendant.client;

import com.example.ascendant.AscendantMod;
import com.example.ascendant.item.VoidBladeItem;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

@Mod.EventBusSubscriber(modid = AscendantMod.MODID, value = Dist.CLIENT)
public class VoidBladeTooltip {

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof VoidBladeItem)) {
            return;
        }
        List<Component> lines = event.getToolTip();
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).getString();
            lines.set(i, Component.literal(text.contains("Attack Damage") ? "END" : "???"));
        }
    }
}
