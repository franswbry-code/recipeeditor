package com.example.recipeeditor;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;

/**
 * Menu de baú (3 linhas) usado como editor:
 * grade 3x3 à esquerda, item resultado à direita.
 */
public class EditorMenu extends ChestMenu {
    public static final int[] GRID = {1, 2, 3, 10, 11, 12, 19, 20, 21};
    public static final int RESULT = 15;
    private static final int ARROW = 13;

    private final SimpleContainer box;
    private final boolean shapeless;

    public EditorMenu(int id, Inventory inv, boolean shapeless) {
        this(id, inv, new SimpleContainer(27), shapeless);
    }

    private EditorMenu(int id, Inventory inv, SimpleContainer box, boolean shapeless) {
        super(MenuType.GENERIC_9x3, id, inv, box, 3);
        this.box = box;
        this.shapeless = shapeless;
        for (int i = 0; i < 27; i++) {
            if (isEditable(i)) continue;
            if (i == ARROW) {
                box.setItem(i, new ItemStack(Items.ARROW).setHoverName(Component.literal("Resultado \u2192")));
            } else {
                box.setItem(i, new ItemStack(Items.GRAY_STAINED_GLASS_PANE).setHoverName(Component.literal(" ")));
            }
        }
    }

    private static boolean isEditable(int i) {
        if (i == RESULT) return true;
        for (int g : GRID) if (g == i) return true;
        return false;
    }

    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        if (slotId >= 0 && slotId < 27 && !isEditable(slotId)) return; // bloqueia os enfeites
        super.clicked(slotId, button, type, player);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        if (slot.container == box && !isEditable(slot.getContainerSlot())) return false;
        return super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        if (index < 27) {
            // do menu para o inventário
            if (!isEditable(index)) return ItemStack.EMPTY;
            if (this.moveItemStackTo(stack, 27, this.slots.size(), true)) {
                if (stack.isEmpty()) slot.set(ItemStack.EMPTY); else slot.setChanged();
            }
        } else {
            // do inventário para a próxima casa vazia da grade (1 item por clique)
            for (int g : GRID) {
                if (box.getItem(g).isEmpty()) {
                    box.setItem(g, stack.split(1));
                    slot.setChanged();
                    break;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!(player instanceof ServerPlayer sp)) return;

        ItemStack result = box.getItem(RESULT).copy();
        ItemStack[] grid = new ItemStack[9];
        for (int i = 0; i < 9; i++) grid[i] = box.getItem(GRID[i]).copy();

        try {
            if (result.isEmpty()) {
                sp.sendSystemMessage(Component.literal("Nada alterado: coloque o item resultado no slot da direita."));
            } else {
                int n = RecipeEditor.editar(sp.server, result.getItem(), result.getCount(), grid, shapeless);
                sp.sendSystemMessage(Component.literal("Receita salva! (" + n + " receita(s) original(is) desativada(s))"));
            }
        } catch (IllegalStateException e) {
            sp.sendSystemMessage(Component.literal("Nada alterado: " + e.getMessage()));
        } catch (IOException e) {
            sp.sendSystemMessage(Component.literal("Erro ao salvar: " + e.getMessage()));
        } finally {
            // devolve tudo que o jogador colocou
            giveBack(sp, result);
            for (ItemStack s : grid) giveBack(sp, s);
            box.clearContent();
        }
    }

    private static void giveBack(ServerPlayer p, ItemStack s) {
        if (s.isEmpty()) return;
        if (!p.getInventory().add(s)) p.drop(s, false);
    }
}
