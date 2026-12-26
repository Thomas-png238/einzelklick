
package makro;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

@Mod(modid = "makro", name = "Makro", version = "1.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class MakroMod {

    /** Alles, was in einem Tick (1/20 Sekunde) passiert ist. */
    private static class Frame {
        boolean[] keys;
        float yaw, pitch;
        int slot;
        List<String> chat = new ArrayList<String>();
        List<Move> moves = new ArrayList<Move>();
    }

    /** Ein Shift + Rechtsklick: 1 Item aus dem Inventar in die Hotbar. */
    private static class Move {
        int slot;
        ItemStack item;
    }

    private static MakroMod instance;
    private final List<Move> pendingMoves = new ArrayList<Move>();

    private final Minecraft mc = Minecraft.getMinecraft();
    private final KeyBinding recordKey =
            new KeyBinding("Aufnahme start/stopp", Keyboard.KEY_R, "Makro");
    private final KeyBinding playKey =
            new KeyBinding("Abspielen start/stopp", Keyboard.KEY_P, "Makro");

    private final List<Frame> frames = new ArrayList<Frame>();
    private final List<String> pendingChat = new ArrayList<String>();
    private boolean recording, playing;
    private boolean[] lastKeys;
    private int position;
    private Field chatField;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        instance = this;
        chatField = ReflectionHelper.findField(GuiChat.class, "inputField", "field_146415_a");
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

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (recordKey.isPressed()) {
            if (playing) stopPlaying();
            recording = !recording;
            if (recording) {
                frames.clear();
                pendingChat.clear();
                pendingMoves.clear();
                say("\u00a7cAufnahme laeuft");
            } else {
                finishRecording();
            }
        }
        if (playKey.isPressed()) {
            if (playing) {
                stopPlaying();
            } else if (recording) {
                say("Erst die Aufnahme stoppen");
            } else if (frames.isEmpty()) {
                say("Noch nichts aufgenommen");
            } else {
                playing = true;
                position = 0;
                lastKeys = new boolean[tracked().length];
                say("\u00a7aMakro laeuft");
            }
        }
    }

    private void finishRecording() {
        boolean hasChat = false;
        for (Frame f : frames) hasChat |= !f.chat.isEmpty() || !f.moves.isEmpty();
        // Befehle hoechstens alle 2 Sekunden wiederholen, sonst Spam-Kick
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

    /** Merkt sich Nachrichten und Befehle beim Druck auf Enter. */
    @SubscribeEvent
    public void onChat(GuiScreenEvent.KeyboardInputEvent.Pre event) {
        if (!recording || !(event.gui instanceof GuiChat)) return;
        int key = Keyboard.getEventKey();
        if (!Keyboard.getEventKeyState()
                || (key != Keyboard.KEY_RETURN && key != Keyboard.KEY_NUMPADENTER)) return;
        try {
            String text = ((GuiTextField) chatField.get(event.gui)).getText().trim();
            if (!text.isEmpty()) pendingChat.add(text);
        } catch (IllegalAccessException e) {
            say("Befehl konnte nicht gelesen werden");
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (mc.thePlayer == null) {
            recording = false;
            if (playing) stopPlaying();
            return;
        }
        // Waehrend ein Menue offen ist, wird pausiert
        if (mc.currentScreen != null) return;

        if (recording && event.phase == TickEvent.Phase.END) record();
        if (playing && event.phase == TickEvent.Phase.START) play();
    }

    private void record() {
        KeyBinding[] binds = tracked();
        Frame f = new Frame();
        f.keys = new boolean[binds.length];
        for (int i = 0; i < binds.length; i++) f.keys[i] = binds[i].isKeyDown();
        f.yaw = mc.thePlayer.rotationYaw;
        f.pitch = mc.thePlayer.rotationPitch;
        f.slot = mc.thePlayer.inventory.currentItem;
        f.chat.addAll(pendingChat);
        pendingChat.clear();
        f.moves.addAll(pendingMoves);
        pendingMoves.clear();
        frames.add(f);
    }

    private void play() {
        Frame f = frames.get(position);
        KeyBinding[] binds = tracked();
        mc.thePlayer.rotationYaw = f.yaw;
        mc.thePlayer.rotationPitch = f.pitch;
        mc.thePlayer.inventory.currentItem = f.slot;
        for (int i = 0; i < binds.length; i++) {
            int code = binds[i].getKeyCode();
            KeyBinding.setKeyBindState(code, f.keys[i]);
            if (f.keys[i] && !lastKeys[i]) KeyBinding.onTick(code);
            lastKeys[i] = f.keys[i];
        }
        for (Move move : f.moves) moveToHotbar(move);
        for (String text : f.chat) {
            if (ClientCommandHandler.instance.executeCommand(mc.thePlayer, text) == 0) {
                mc.thePlayer.sendChatMessage(text);
            }
        }
        position = (position + 1) % frames.size();
    }

    /** Wird von EinzelKlick aufgerufen. */
    public static void recordMove(int slot, ItemStack item) {
        if (instance == null || !instance.recording) return;
        if (slot < 9 || slot > 35) {
            instance.say("Klicks aus Kisten werden nicht aufgenommen");
            return;
        }
        Move move = new Move();
        move.slot = slot;
        move.item = item;
        instance.pendingMoves.add(move);
    }

    private void moveToHotbar(Move move) {
        if (mc.thePlayer.inventory.getItemStack() != null) return;
        Container inv = mc.thePlayer.inventoryContainer;

        // Erst der aufgenommene Platz, sonst dasselbe Item woanders suchen
        int source = same(inv, move.slot, move.item) ? move.slot : -1;
        for (int i = 9; i <= 35 && source == -1; i++) {
            if (same(inv, i, move.item)) source = i;
        }
        if (source == -1) return;

        // Hotbar sind im eigenen Inventar die Plaetze 36 bis 44
        int target = -1;
        for (int i = 36; i <= 44; i++) {
            ItemStack other = inv.getSlot(i).getStack();
            if (other == null) {
                if (target == -1) target = i;
            } else if (same(inv, i, move.item) && other.stackSize < other.getMaxStackSize()) {
                target = i;
                break;
            }
        }
        if (target == -1) return;

        click(inv, source, 0);
        click(inv, target, 1);
        click(inv, source, 0);
    }

    private boolean same(Container inv, int slot, ItemStack item) {
        ItemStack other = inv.getSlot(slot).getStack();
        return other != null && ItemStack.areItemsEqual(item, other)
                && ItemStack.areItemStackTagsEqual(item, other);
    }

    private void click(Container inv, int slot, int button) {
        mc.playerController.windowClick(inv.windowId, slot, button, 0, mc.thePlayer);
    }

    private void stopPlaying() {
        playing = false;
        for (KeyBinding bind : tracked()) {
            KeyBinding.setKeyBindState(bind.getKeyCode(), false);
        }
        say("Makro gestoppt");
    }

    private void say(String text) {
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("[Makro] " + text));
        }
    }
}

