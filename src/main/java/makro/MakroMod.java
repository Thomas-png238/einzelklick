package makro;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Makro-Recorder fuer Singleplayer, LAN und eingetragene Server von Freunden. */
@Mod(modid = "makro", name = "Makro", version = "1.2",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class MakroMod {

    private static class Frame {
        boolean[] keys;
        float yaw, pitch;
        int slot;
        boolean gui, inventory;
        List<String> chat = new ArrayList<String>();
        List<Click> clicks = new ArrayList<Click>();
    }

    private static class Click {
        int slot, button, mode;
        ItemStack one; // gesetzt bei Shift + Rechtsklick (1 Item in die Hotbar)
    }

    /** Adresse eures eigenen Servers, klein geschrieben, z. B. "meinserver.example.net". */
    private static final String[] FRIEND_SERVERS = {"alt.griefergames.net"};

    private final Minecraft mc = Minecraft.getMinecraft();
    private final KeyBinding recordKey =
            new KeyBinding("Aufnahme start/stopp", Keyboard.KEY_R, "Makro");
    private final KeyBinding playKey =
            new KeyBinding("Abspielen start/stopp", Keyboard.KEY_P, "Makro");

    private final List<Frame> frames = new ArrayList<Frame>();
    private final List<String> pendingChat = new ArrayList<String>();
    private final List<Click> pendingClicks = new ArrayList<Click>();
    private boolean recording, playing, wasGui;
    private boolean[] lastKeys;
    private int position, waiting;
    private Field chatField, slotField;

    /** Wird noch von EinzelKlick aufgerufen; Klicks werden jetzt hier selbst erfasst. */
    public static void recordMove(int slot, ItemStack item) {
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        chatField = ReflectionHelper.findField(GuiChat.class, "inputField", "field_146415_a");
        slotField = ReflectionHelper.findField(GuiContainer.class, "theSlot", "field_147006_u");
        ClientRegistry.registerKeyBinding(recordKey);
        ClientRegistry.registerKeyBinding(playKey);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private KeyBinding[] tracked() {
        GameSettings s = mc.gameSettings;
        return new KeyBinding[]{s.keyBindForward, s.keyBindBack, s.keyBindLeft,
                s.keyBindRight, s.keyBindJump, s.keyBindSneak, s.keyBindSprint,
                s.keyBindAttack, s.keyBindUseItem, s.keyBindDrop};
    }

    private boolean allowed() {
    if (mc.isSingleplayer()) return true;
    if (mc.getCurrentServerData() == null) return false;
    String ip = mc.getCurrentServerData().serverIP;
    if (ip == null) return false;
    ip = ip.toLowerCase().trim().split(":")[0];
    if (ip.equals("localhost")
            || ip.matches("(127|10)(\\.\\d+){3}|192\\.168(\\.\\d+){2}|172\\.(1[6-9]|2\\d|3[01])(\\.\\d+){2}")) {
        return true;
    }
    for (String server : FRIEND_SERVERS) {
        String s = server.toLowerCase().trim().split(":")[0];
        if (ip.equals(s) || ip.endsWith("." + s)) return true;
    }
    return false;
}
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        boolean record = recordKey.isPressed();
        boolean play = playKey.isPressed();
        if ((record || play) && !allowed()) {
            say("Auf diesem Server gesperrt");
            return;
        }
        if (record) {
            if (playing) stopPlaying();
            recording = !recording;
            if (recording) {
                frames.clear();
                pendingChat.clear();
                pendingClicks.clear();
                say("\u00a7cAufnahme laeuft");
            } else {
                finishRecording();
            }
        }
        if (play) {
            if (playing) {
                stopPlaying();
            } else if (recording) {
                say("Erst die Aufnahme stoppen");
            } else if (frames.isEmpty()) {
                say("Noch nichts aufgenommen");
            } else {
                playing = true;
                wasGui = false;
                position = 0;
                waiting = 0;
                lastKeys = new boolean[tracked().length];
                say("\u00a7aMakro laeuft");
            }
        }
    }

    private void finishRecording() {
        boolean hasChat = false;
        for (Frame f : frames) hasChat |= !f.chat.isEmpty();
        while (hasChat && frames.size() < 40) {
            Frame last = frames.get(frames.size() - 1);
            Frame pause = new Frame();
            pause.keys = new boolean[last.keys.length];
            pause.yaw = last.yaw;
            pause.pitch = last.pitch;
            pause.slot = last.slot;
            frames.add(pause);
        }
        say("Aufnahme gespeichert (" + frames.size() / 20 + " s)");
    }

    /** Chat und Befehle merken; Abspielen auch in Menues stoppen koennen. */
    @SubscribeEvent
    public void onGuiKey(GuiScreenEvent.KeyboardInputEvent.Pre event) {
        if (!Keyboard.getEventKeyState()) return;
        int key = Keyboard.getEventKey();
        if (playing && key == playKey.getKeyCode()) {
            stopPlaying();
            event.setCanceled(true);
            return;
        }
        if (!recording || !(event.gui instanceof GuiChat)
                || (key != Keyboard.KEY_RETURN && key != Keyboard.KEY_NUMPADENTER)) return;
        try {
            String text = ((GuiTextField) chatField.get(event.gui)).getText().trim();
            if (!text.isEmpty()) pendingChat.add(text);
        } catch (IllegalAccessException e) {
            say("Befehl konnte nicht gelesen werden");
        }
    }

    /** Laeuft vor EinzelKlick, damit der Stapel noch unveraendert ist. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onGuiMouse(GuiScreenEvent.MouseInputEvent.Pre event) {
        int button = Mouse.getEventButton();
        if (!recording || !Mouse.getEventButtonState() || (button != 0 && button != 1)) return;
        if (!(event.gui instanceof GuiContainer) || event.gui instanceof GuiContainerCreative) return;
        Slot slot;
        try {
            slot = (Slot) slotField.get(event.gui);
        } catch (IllegalAccessException e) {
            return;
        }
        if (slot == null) return;

        boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)
                || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
        Click c = new Click();
        c.slot = slot.slotNumber;
        c.button = button;
        c.mode = shift ? 1 : 0;
        if (shift && button == 1 && !isHotbar(slot) && slot.getHasStack()
                && slot.getStack().stackSize > 1
                && mc.thePlayer.inventory.getItemStack() == null) {
            c.one = slot.getStack().copy();
        }
        pendingClicks.add(c);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (mc.thePlayer == null || !allowed()) {
            recording = false;
            if (playing) stopPlaying();
            return;
        }
        // Chat und Pausenmenue halten Aufnahme und Abspielen an
        if (mc.currentScreen != null && !(mc.currentScreen instanceof GuiContainer)) return;

        if (recording && event.phase == TickEvent.Phase.END) record();
        if (playing && event.phase == TickEvent.Phase.START) play();
    }

    private void record() {
        KeyBinding[] binds = tracked();
        Frame f = new Frame();
        f.gui = mc.currentScreen != null;
        f.inventory = mc.currentScreen instanceof GuiInventory;
        f.keys = new boolean[binds.length];
        for (int i = 0; i < binds.length; i++) f.keys[i] = !f.gui && binds[i].isKeyDown();
        f.yaw = mc.thePlayer.rotationYaw;
        f.pitch = mc.thePlayer.rotationPitch;
        f.slot = mc.thePlayer.inventory.currentItem;
        f.chat.addAll(pendingChat);
        pendingChat.clear();
        f.clicks.addAll(pendingClicks);
        pendingClicks.clear();
        frames.add(f);
    }

    private void play() {
        Frame f = frames.get(position);
        if (f.gui && mc.currentScreen == null) {
            if (f.inventory) {
                mc.displayGuiScreen(new GuiInventory(mc.thePlayer));
            } else {
                release();
                if (++waiting > 100) {
                    say("Menue hat sich nicht geoeffnet");
                    stopPlaying();
                }
                return; // warten, bis Kiste oder Dorfbewohner offen ist
            }
        }
        waiting = 0;
        if (!f.gui && wasGui && mc.currentScreen != null) mc.thePlayer.closeScreen();
        wasGui = f.gui;

        mc.thePlayer.rotationYaw = f.yaw;
        mc.thePlayer.rotationPitch = f.pitch;
        mc.thePlayer.inventory.currentItem = f.slot;
        KeyBinding[] binds = tracked();
        for (int i = 0; i < binds.length; i++) {
            int code = binds[i].getKeyCode();
            KeyBinding.setKeyBindState(code, f.keys[i]);
            if (f.keys[i] && !lastKeys[i]) KeyBinding.onTick(code);
            lastKeys[i] = f.keys[i];
        }
        for (Click c : f.clicks) replay(c);
        for (String text : f.chat) {
            if (ClientCommandHandler.instance.executeCommand(mc.thePlayer, text) == 0) {
                mc.thePlayer.sendChatMessage(text);
            }
        }
        position = (position + 1) % frames.size();
    }

    private void replay(Click c) {
        Container box = mc.thePlayer.openContainer;
        if (c.slot >= box.inventorySlots.size()) return;
        if (c.one == null) {
            click(box, c.slot, c.button, c.mode);
            return;
        }
        if (mc.thePlayer.inventory.getItemStack() != null) return;

        // Erst der alte Platz, sonst dasselbe Item im selben Bereich suchen
        Slot source = box.getSlot(c.slot);
        boolean own = source.inventory == mc.thePlayer.inventory;
        if (!same(source.getStack(), c.one)) {
            source = null;
            for (Slot s : box.inventorySlots) {
                if ((s.inventory == mc.thePlayer.inventory) == own && !isHotbar(s)
                        && same(s.getStack(), c.one)) {
                    source = s;
                    break;
                }
            }
        }
        if (source == null) return;

        Slot target = null;
        for (Slot s : box.inventorySlots) {
            if (!isHotbar(s)) continue;
            if (!s.getHasStack()) {
                if (target == null) target = s;
            } else if (same(s.getStack(), c.one)
                    && s.getStack().stackSize < s.getStack().getMaxStackSize()) {
                target = s;
                break;
            }
        }
        if (target == null) return;

        click(box, source.slotNumber, 0, 0);
        click(box, target.slotNumber, 1, 0);
        click(box, source.slotNumber, 0, 0);
    }

    private boolean isHotbar(Slot slot) {
        return slot.inventory == mc.thePlayer.inventory && slot.getSlotIndex() < 9;
    }

    private boolean same(ItemStack a, ItemStack b) {
        return a != null && ItemStack.areItemsEqual(a, b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    private void click(Container box, int slot, int button, int mode) {
        mc.playerController.windowClick(box.windowId, slot, button, mode, mc.thePlayer);
    }

    private void release() {
        for (KeyBinding bind : tracked()) {
            KeyBinding.setKeyBindState(bind.getKeyCode(), false);
        }
    }

    private void stopPlaying() {
        playing = false;
        release();
        say("Makro gestoppt");
    }

    private void say(String text) {
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("[Makro] " + text));
        }
    }
}
