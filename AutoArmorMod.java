package com.example.autoarmor;

import java.io.IOException;

import org.lwjgl.input.Keyboard;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod(modid = AutoArmorMod.MODID, version = AutoArmorMod.VERSION, acceptedMinecraftVersions = "[1.8.9]")
public class AutoArmorMod {
    public static final String MODID = "autoarmor";
    public static final String VERSION = "1.3";

    // ---- Configuracion (se cambia desde el menu) ----
    static boolean enabled = true;
    static boolean warnings = true;
    static boolean hotbarSet = true; // set de emergencia en la hotbar (casillas 6-9)
    static boolean regenAlert = true; // spam en el chat cuando se acaba la regeneracion
    static int regenSeconds = 5;     // avisar cuando queden estos segundos de regeneracion
    static int delayTicks = 3;       // ticks entre clicks
    static int minPercent = 20;      // cambia de pieza cuando le quede este % o menos

    private static Configuration config;
    private static boolean openGuiNext = false;

    private KeyBinding keyOpen;
    private int tickCounter = 0;
    private int warnCounter = 0;
    private int regenCounter = 0;
    private int restoreSlot = -1;        // casilla de la hotbar a la que hay que volver
    private boolean lastEmergency = false;
    private String lastWarning = "";

    private final Minecraft mc = Minecraft.getMinecraft();

    private static final String[] PART_NAMES = {"Casco", "Peto", "Pantalones", "Botas"};

    // Set de emergencia en la hotbar: casco=casilla 6, peto=7, pantalones=8, botas=9
    // En el contenedor del jugador la casilla N de la hotbar es el slot 35+N -> 41..44
    private static final int HOTBAR_SLOT_BASE = 41;
    private static final int HOTBAR_INDEX_BASE = 5; // indice 0-8 de la hotbar (casilla 6 = indice 5)

    // ---------------- Inicio / config ----------------

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = new Configuration(event.getSuggestedConfigurationFile());
        loadConfig();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        keyOpen = new KeyBinding("Menu AutoArmor", Keyboard.KEY_RSHIFT, "AutoArmor");
        ClientRegistry.registerKeyBinding(keyOpen);
        ClientCommandHandler.instance.registerCommand(new AutoArmorCommand());
        MinecraftForge.EVENT_BUS.register(this);
    }

    static void loadConfig() {
        config.load();
        enabled = config.getBoolean("enabled", "general", true, "Activar el mod");
        warnings = config.getBoolean("warnings", "general", true, "Avisos en el chat");
        hotbarSet = config.getBoolean("hotbarSet", "general", true, "Set de emergencia en la hotbar");
        regenAlert = config.getBoolean("regenAlert", "general", true, "Avisar cuando se acabe la regeneracion");
        regenSeconds = config.getInt("regenSeconds", "general", 5, 1, 30, "Segundos de regeneracion para avisar");
        delayTicks = config.getInt("delayTicks", "general", 3, 1, 20, "Ticks entre clicks");
        minPercent = config.getInt("minPercent", "general", 20, 5, 50, "Porcentaje de durabilidad para cambiar");
        if (config.hasChanged()) config.save();
    }

    static void saveConfig() {
        if (config == null) return;
        config.get("general", "enabled", true).set(enabled);
        config.get("general", "warnings", true).set(warnings);
        config.get("general", "hotbarSet", true).set(hotbarSet);
        config.get("general", "regenAlert", true).set(regenAlert);
        config.get("general", "regenSeconds", 5).set(regenSeconds);
        config.get("general", "delayTicks", 3).set(delayTicks);
        config.get("general", "minPercent", 20).set(minPercent);
        config.save();
    }

    // ---------------- Logica principal ----------------

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.playerController == null) return;

        // Volver a la casilla de la hotbar que tenias seleccionada antes del click derecho
        if (restoreSlot != -1) {
            player.inventory.currentItem = restoreSlot;
            restoreSlot = -1;
            return;
        }

        // Abrir menu (tecla o comando)
        if (mc.currentScreen == null && (openGuiNext || keyOpen.isPressed())) {
            openGuiNext = false;
            mc.displayGuiScreen(new ConfigGui());
            return;
        }

        // Aviso de Regeneracion (independiente del resto del mod)
        if (regenAlert) checkRegen(player);

        if (!enabled) return;

        // Solo con pantalla limpia o inventario propio abierto (windowId 0)
        if (mc.currentScreen != null && !(mc.currentScreen instanceof GuiInventory)) return;

        // Todas las piezas estan al minPercent% o menos y no hay repuesto bueno
        boolean emergency = isEmergency(player);
        if (emergency != lastEmergency) {
            lastEmergency = emergency;
            if (emergency && warnings) {
                String extra = hotbarSet ? " Set de emergencia en la hotbar (casillas 6-9)." : "";
                player.addChatMessage(new ChatComponentText(
                        "\u00a7c[AutoArmor] Todas tus armors estan al " + minPercent + "% o menos." + extra));
            }
        }

        // Aviso parcial (algunas piezas gastadas sin repuesto)
        if (warnings && ++warnCounter >= 40) {
            warnCounter = 0;
            if (!emergency) checkWarning(player);
        }

        if (tickCounter > 0) {
            tickCounter--;
            return;
        }

        // 1) Se rompio una pieza: click derecho en su casilla de la hotbar
        if (emergency && hotbarSet && tryRightClickEquip(player)) return;

        // 2) Logica normal de cambio de armadura
        for (int type = 0; type < 4; type++) { // 0 casco, 1 peto, 2 pantalones, 3 botas
            ItemStack equipped = player.inventory.armorInventory[3 - type];
            // La pieza puesta esta "gastada" si le queda minPercent% o menos
            boolean equippedOk = equipped != null && isUsable(equipped);

            // Mejor pieza con durabilidad suficiente (si la puesta esta gastada, cualquiera sirve)
            double equippedScore = equippedOk ? score(equipped) : -1;
            int bestSlot = findBest(player, type, true, equippedScore);

            // Si no queda ninguna pieza buena, usar la mejor de todas ignorando el porcentaje
            if (bestSlot == -1 && !equippedOk) {
                double fallbackScore = equipped != null ? score(equipped) : -1;
                bestSlot = findBest(player, type, false, fallbackScore);
            }

            if (bestSlot == -1) continue;

            if (equipped != null) {
                // Quitar la pieza peor (shift-click sobre el slot de armadura; necesita hueco libre)
                click(5 + type, 0, 1);
            } else {
                // Slot vacio: shift-click equipa la pieza directamente
                click(bestSlot, 0, 1);
            }
            tickCounter = delayTicks;
            return; // una accion por ciclo
        }

        // 3) Si no hubo nada que cambiar, acomodar el set de emergencia en la hotbar
        if (emergency && hotbarSet) arrangeHotbarSet(player);
    }

    // Spamea el chat (solo local) cuando la regeneracion esta por acabarse
    private void checkRegen(EntityPlayerSP player) {
        PotionEffect eff = player.getActivePotionEffect(Potion.regeneration);
        if (eff == null) {
            regenCounter = 0;
            return;
        }
        int ticksLeft = eff.getDuration();
        if (ticksLeft > regenSeconds * 20) {
            regenCounter = 0;
            return;
        }
        if (regenCounter-- > 0) return;
        regenCounter = 4; // un mensaje cada 4 ticks (0,2 s)
        double secs = ticksLeft / 20.0;
        player.addChatMessage(new ChatComponentText(
                "\u00a7c\u00a7l[AutoArmor] REGENERACION se acaba! " + String.format("%.1f", secs) + "s"));
    }

    // true si TODAS las partes estan gastadas (o vacias) y no queda ninguna pieza buena en ningun lado
    private boolean isEmergency(EntityPlayerSP player) {
        boolean any = false;
        for (int type = 0; type < 4; type++) {
            ItemStack equipped = player.inventory.armorInventory[3 - type];
            if (equipped != null) {
                any = true;
                if (isUsable(equipped)) return false;
            }
            if (findBest(player, type, true, -1) != -1) return false;
            if (findBest(player, type, false, -1) != -1) any = true;
        }
        return any;
    }

    // Pone la mejor pieza de cada tipo en su casilla de la hotbar (6 casco, 7 peto, 8 pantalones, 9 botas)
    private void arrangeHotbarSet(EntityPlayerSP player) {
        for (int type = 0; type < 4; type++) {
            int target = HOTBAR_SLOT_BASE + type;
            ItemStack inTarget = player.inventoryContainer.getSlot(target).getStack();
            double targetScore = -1;
            if (inTarget != null && inTarget.getItem() instanceof ItemArmor
                    && ((ItemArmor) inTarget.getItem()).armorType == type) {
                targetScore = score(inTarget);
            }

            int best = findBest(player, type, false, targetScore);
            if (best == -1) continue;

            // Cambia de lugar la pieza con la casilla de la hotbar (reemplaza lo que haya ahi)
            click(best, HOTBAR_INDEX_BASE + type, 2);
            tickCounter = delayTicks;
            return;
        }
    }

    // Si una pieza se rompio, selecciona su casilla de la hotbar, da click derecho y vuelve a la casilla anterior
    private boolean tryRightClickEquip(EntityPlayerSP player) {
        if (mc.currentScreen != null || mc.theWorld == null || player.isUsingItem()) return false;

        for (int type = 0; type < 4; type++) {
            if (player.inventory.armorInventory[3 - type] != null) continue; // esa parte sigue puesta

            ItemStack stack = player.inventoryContainer.getSlot(HOTBAR_SLOT_BASE + type).getStack();
            if (stack == null || !(stack.getItem() instanceof ItemArmor)) continue;
            if (((ItemArmor) stack.getItem()).armorType != type) continue;

            // Solo si no hay una pieza mejor en otro lado
            if (findBest(player, type, false, score(stack)) != -1) continue;

            restoreSlot = player.inventory.currentItem;
            player.inventory.currentItem = HOTBAR_INDEX_BASE + type;
            mc.playerController.sendUseItem(player, mc.theWorld, player.inventory.getCurrentItem());
            tickCounter = delayTicks;
            return true;
        }
        return false;
    }

    // Avisa una vez cuando una pieza puesta esta gastada y no hay repuesto bueno
    private void checkWarning(EntityPlayerSP player) {
        StringBuilder sb = new StringBuilder();
        for (int type = 0; type < 4; type++) {
            ItemStack equipped = player.inventory.armorInventory[3 - type];
            if (equipped == null || isUsable(equipped)) continue;
            if (findBest(player, type, true, -1) != -1) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(PART_NAMES[type]);
        }

        String current = sb.toString();
        if (current.isEmpty()) {
            lastWarning = "";
            return;
        }
        if (!current.equals(lastWarning)) {
            lastWarning = current;
            player.addChatMessage(new ChatComponentText(
                    "\u00a7c[AutoArmor] Sin repuestos buenos (menos de " + minPercent + "%): " + current));
        }
    }

    // Devuelve el slot (9-44) de la mejor pieza del tipo dado con score mayor a minScore, o -1
    private int findBest(EntityPlayerSP player, int type, boolean onlyUsable, double minScore) {
        int bestSlot = -1;
        double bestScore = minScore;

        for (int slot = 9; slot < 45; slot++) {
            ItemStack stack = player.inventoryContainer.getSlot(slot).getStack();
            if (stack == null || !(stack.getItem() instanceof ItemArmor)) continue;
            if (((ItemArmor) stack.getItem()).armorType != type) continue;
            if (onlyUsable && !isUsable(stack)) continue;

            double s = score(stack);
            if (s > bestScore) {
                bestScore = s;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    private double score(ItemStack stack) {
        ItemArmor armor = (ItemArmor) stack.getItem();
        double value = armor.damageReduceAmount;
        value += EnchantmentHelper.getEnchantmentLevel(Enchantment.protection.effectId, stack) * 0.75;
        value += EnchantmentHelper.getEnchantmentLevel(Enchantment.unbreaking.effectId, stack) * 0.05;
        return value;
    }

    // true si a la pieza le queda mas del minPercent% de su durabilidad
    private boolean isUsable(ItemStack stack) {
        if (!stack.isItemStackDamageable()) return true;
        int max = stack.getMaxDamage();
        int remaining = max - stack.getItemDamage();
        return (double) remaining / max > minPercent / 100.0;
    }

    private void click(int slot, int button, int mode) {
        mc.playerController.windowClick(mc.thePlayer.inventoryContainer.windowId, slot, button, mode, mc.thePlayer);
    }

    // ---------------- Comando /autoarmor ----------------

    public static class AutoArmorCommand extends CommandBase {
        @Override
        public String getCommandName() {
            return "autoarmor";
        }

        @Override
        public String getCommandUsage(ICommandSender sender) {
            return "/autoarmor";
        }

        @Override
        public void processCommand(ICommandSender sender, String[] args) throws CommandException {
            openGuiNext = true; // se abre en el siguiente tick (el chat se cierra primero)
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 0;
        }

        @Override
        public boolean canCommandSenderUseCommand(ICommandSender sender) {
            return true;
        }
    }

    // ---------------- Menu de configuracion ----------------

    public static class ConfigGui extends GuiScreen {
        private GuiButton bEnabled;
        private GuiButton bWarn;
        private GuiButton bHotbar;
        private GuiButton bRegen;
        private int rowDelay, rowPercent, rowRegen;

        @Override
        public void initGui() {
            buttonList.clear();
            int cx = width / 2;
            int y = height / 2 - 85;
            int step = 22;

            bEnabled = new GuiButton(0, cx - 100, y, 200, 20, "");
            y += step;
            bWarn = new GuiButton(1, cx - 100, y, 200, 20, "");
            y += step;
            bHotbar = new GuiButton(7, cx - 100, y, 200, 20, "");
            y += step;
            bRegen = new GuiButton(8, cx - 100, y, 200, 20, "");
            y += step;
            buttonList.add(bEnabled);
            buttonList.add(bWarn);
            buttonList.add(bHotbar);
            buttonList.add(bRegen);

            rowDelay = y;
            buttonList.add(new GuiButton(2, cx - 100, y, 20, 20, "-"));
            buttonList.add(new GuiButton(3, cx + 80, y, 20, 20, "+"));
            y += step;
            rowPercent = y;
            buttonList.add(new GuiButton(4, cx - 100, y, 20, 20, "-"));
            buttonList.add(new GuiButton(5, cx + 80, y, 20, 20, "+"));
            y += step;
            rowRegen = y;
            buttonList.add(new GuiButton(9, cx - 100, y, 20, 20, "-"));
            buttonList.add(new GuiButton(10, cx + 80, y, 20, 20, "+"));
            y += step + 4;

            buttonList.add(new GuiButton(6, cx - 100, y, 200, 20, "Listo"));
            updateLabels();
        }

        private void updateLabels() {
            bEnabled.displayString = "Mod: " + (enabled ? "\u00a7aACTIVADO" : "\u00a7cDESACTIVADO");
            bWarn.displayString = "Avisos en chat: " + (warnings ? "\u00a7aSI" : "\u00a7cNO");
            bHotbar.displayString = "Set de emergencia (hotbar 6-9): " + (hotbarSet ? "\u00a7aSI" : "\u00a7cNO");
            bRegen.displayString = "Aviso de regeneracion: " + (regenAlert ? "\u00a7aSI" : "\u00a7cNO");
        }

        @Override
        protected void actionPerformed(GuiButton button) throws IOException {
            switch (button.id) {
                case 0: enabled = !enabled; break;
                case 1: warnings = !warnings; break;
                case 7: hotbarSet = !hotbarSet; break;
                case 8: regenAlert = !regenAlert; break;
                case 2: delayTicks = Math.max(1, delayTicks - 1); break;
                case 3: delayTicks = Math.min(20, delayTicks + 1); break;
                case 4: minPercent = Math.max(5, minPercent - 5); break;
                case 5: minPercent = Math.min(50, minPercent + 5); break;
                case 9: regenSeconds = Math.max(1, regenSeconds - 1); break;
                case 10: regenSeconds = Math.min(30, regenSeconds + 1); break;
                case 6:
                    mc.displayGuiScreen(null);
                    return;
                default: break;
            }
            updateLabels();
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            drawCenteredString(fontRendererObj, "AutoArmor - Configuracion", width / 2, height / 2 - 100, 0xFFFFFF);
            drawCenteredString(fontRendererObj, "Delay: " + delayTicks + " ticks", width / 2, rowDelay + 6, 0xFFFFFF);
            drawCenteredString(fontRendererObj, "Cambiar al: " + minPercent + "%", width / 2, rowPercent + 6, 0xFFFFFF);
            drawCenteredString(fontRendererObj, "Avisar regen a los: " + regenSeconds + "s", width / 2, rowRegen + 6, 0xFFFFFF);
            super.drawScreen(mouseX, mouseY, partialTicks);
        }

        @Override
        public void onGuiClosed() {
            saveConfig();
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }
    }
    }
