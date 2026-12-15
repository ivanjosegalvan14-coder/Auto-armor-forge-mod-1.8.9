package com.example.autoarmor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod(modid = AutoArmorMod.MODID, version = AutoArmorMod.VERSION, acceptedMinecraftVersions = "[1.8.9]")
public class AutoArmorMod {
    public static final String MODID = "autoarmor";
    public static final String VERSION = "1.0";

    private static final int DELAY_TICKS = 3; // ticks entre cada click (sube si el server te kickea)
    private static final int MIN_DURABILITY = 5; // cambia de pieza cuando le queden 5 o menos
    private int tickCounter = 0;

    private final Minecraft mc = Minecraft.getMinecraft();

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.playerController == null) return;

        // Solo con pantalla limpia o inventario propio abierto (windowId 0)
        if (mc.currentScreen != null && !(mc.currentScreen instanceof GuiInventory)) return;

        if (tickCounter > 0) {
            tickCounter--;
            return;
        }

        // Buscar la mejor mejora en el inventario (slots 9-44 del contenedor del jugador)
        for (int type = 0; type < 4; type++) { // 0 casco, 1 peto, 2 pantalones, 3 botas
            ItemStack equipped = player.inventory.armorInventory[3 - type];
            // Si la pieza puesta tiene <= MIN_DURABILITY, se considera "gastada" y se busca reemplazo
            double equippedScore = (equipped != null && isUsable(equipped)) ? score(equipped) : -1;

            int bestSlot = -1;
            double bestScore = equippedScore;

            for (int slot = 9; slot < 45; slot++) {
                ItemStack stack = player.inventoryContainer.getSlot(slot).getStack();
                if (stack == null || !(stack.getItem() instanceof ItemArmor)) continue;
                if (((ItemArmor) stack.getItem()).armorType != type) continue;
                if (!isUsable(stack)) continue; // ignora piezas con poca durabilidad

                double s = score(stack);
                if (s > bestScore) {
                    bestScore = s;
                    bestSlot = slot;
                }
            }

            if (bestSlot == -1) continue;

            if (equipped != null) {
                // Quitar la pieza peor (shift-click sobre el slot de armadura; necesita hueco libre)
                click(5 + type, 0, 1);
            } else {
                // Slot vacío: shift-click equipa la pieza directamente
                click(bestSlot, 0, 1);
            }
            tickCounter = DELAY_TICKS;
            return; // una acción por tick-ciclo
        }
    }

    private double score(ItemStack stack) {
        ItemArmor armor = (ItemArmor) stack.getItem();
        double value = armor.damageReduceAmount;
        value += EnchantmentHelper.getEnchantmentLevel(Enchantment.protection.effectId, stack) * 0.75;
        value += EnchantmentHelper.getEnchantmentLevel(Enchantment.unbreaking.effectId, stack) * 0.05;
        return value;
    }

    // true si a la pieza le quedan más de MIN_DURABILITY puntos de durabilidad
    private boolean isUsable(ItemStack stack) {
        if (!stack.isItemStackDamageable()) return true;
        int remaining = stack.getMaxDamage() - stack.getItemDamage();
        return remaining > MIN_DURABILITY;
    }

    private void click(int slot, int button, int mode) {
        mc.playerController.windowClick(mc.thePlayer.inventoryContainer.windowId, slot, button, mode, mc.thePlayer);
    }
}
