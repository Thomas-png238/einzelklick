package einzelklick;

import makro.MakroMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.reflect.Field;

@Mod(modid = "einzelklick", name = "EinzelKlick", version = "1.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class EinzelKlickMod {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final KeyBinding toggleKey =
            new KeyBinding("EinzelKlick an/aus", Keyboard.KEY_K, "EinzelKlick");

    private Configuration config;
    private boolean enabled = true;
    private boolean swallowRelease = false;
    private Field hoveredSlotField;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = new Configuration(event.getSuggestedConfigurationFile());
        config.load();
        enabled = config.get("general", "enabled", true).getBoolean(true);
        config.save();

        hoveredSlotField = ReflectionHelper.findField(GuiContainer.class, "theSlot", "field_147006_u");
        ClientRegistry.registerKeyBinding(toggleKey);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (!toggleKey.isPressed()) return;

        enabled = !enabled;
        config.get("general", "enabled", true).set(enabled);
        config.save();
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText(
                    "[EinzelKlick] " + (enabled ? "\u00a7aAN" : "\u00a7cAUS")));
        }
    }

    @SubscribeEvent
    public void onMouse(GuiScreenEvent.MouseInputEvent.Pre event) {
        if (Mouse.getEventButton() != 1) return;

        // Loslassen mit abfangen, sonst legt Minecraft das Item sofort zurueck
        if (!Mouse.getEventButtonState()) {
            if (swallowRelease) {
                swallowRelease = false;
                event.setCanceled(true);
            }
            return;
        }
        swallowRelease = false;

        if (!enabled || !(event.gui instanceof GuiContainer)
                || event.gui instanceof GuiContainerCreative) return;

        GuiContainer gui = (GuiContainer) event.gui;
        Slot source;
        try {
            source = (Slot) hoveredSlotField.get(gui);
        } catch (IllegalAccessException e) {
            return;
        }

        // Nur eingreifen: leere Maus, Stapel mit mehr als 1 Item
        if (source == null || !source.getHasStack()) return;
        if (mc.thePlayer.inventory.getItemStack() != null) return;
        ItemStack stack = source.getStack();
        if (stack.stackSize <= 1) return;
        // Ausgabeslots (Crafting, Ofen) normal behandeln
        if (!source.isItemValid(stack) || !source.canTakeStack(mc.thePlayer)) return;

        Container container = gui.inventorySlots;
        boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)
                || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);

        if (shift) {
            if (isHotbar(source)) return;
            Slot target = findHotbarSlot(container, stack);
            if (target == null) return;

            ItemStack wanted = stack.copy();

            click(gui, source, 0); // ganzen Stapel aufnehmen
            click(gui, target, 1); // 1 Item in die Hotbar
            click(gui, source, 0); // Rest zuruecklegen

            // Fuer die Makro-Aufnahme merken (-1 = nicht aus dem eigenen Inventar)
            boolean own = source.inventory == mc.thePlayer.inventory;
            MakroMod.recordMove(own ? source.getSlotIndex() : -1, wanted);
        } else {
            Slot temp = findEmptySlot(container, source, stack);
            if (temp == null) { // Inventar voll: nichts tun
                swallowRelease = true;
                event.setCanceled(true);
                return;
            }

            click(gui, source, 0); // ganzen Stapel aufnehmen
            click(gui, temp, 1);   // 1 Item zwischenlagern
            click(gui, source, 0); // Rest zuruecklegen
            click(gui, temp, 0);   // das eine Item aufnehmen
        }

        swallowRelease = true;
        event.setCanceled(true);
    }

    private void click(GuiContainer gui, Slot slot, int button) {
        mc.playerController.windowClick(
                gui.inventorySlots.windowId, slot.slotNumber, button, 0, mc.thePlayer);
    }

    private boolean isHotbar(Slot slot) {
        return slot.inventory == mc.thePlayer.inventory && slot.getSlotIndex() < 9;
    }

    /** Erst passenden angefangenen Stapel suchen, dann leeren Platz. */
    private Slot findHotbarSlot(Container container, ItemStack stack) {
        Slot empty = null;
        for (Slot slot : container.inventorySlots) {
            if (!isHotbar(slot)) continue;
            if (!slot.getHasStack()) {
                if (empty == null && slot.isItemValid(stack)) empty = slot;
                continue;
            }
            ItemStack other = slot.getStack();
            if (ItemStack.areItemsEqual(stack, other)
                    && ItemStack.areItemStackTagsEqual(stack, other)
                    && other.stackSize < other.getMaxStackSize()) {
                return slot;
            }
        }
        return empty;
    }

    /** Freier Platz im eigenen Inventar (ohne Ruestung). */
    private Slot findEmptySlot(Container container, Slot source, ItemStack stack) {
        for (Slot slot : container.inventorySlots) {
            boolean ownInventory = slot.inventory == mc.thePlayer.inventory
                    && slot.getSlotIndex() < 36;
            if (slot != source && ownInventory && !slot.getHasStack() && slot.isItemValid(stack)) {
                return slot;
            }
        }
        return null;
    }
}
