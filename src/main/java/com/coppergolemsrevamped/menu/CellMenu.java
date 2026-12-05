package com.coppergolemsrevamped.menu;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Shared base of the server-side chest menus ({@link GolemMenu}, {@link HallMenu}): a vanilla 9x6 chest menu whose 54
 * top slots are fixed {@link ViewSlot}s routing to the {@link Cell}s of the current view, so a view change is a swap of
 * the cell array (no reopen, the mouse stays put). Holds the click filtering for icon cells in one place: only PICKUP and
 * QUICK_MOVE reach a control, every other input on an icon cell is dropped. Cell index = row * 9 + column; the player
 * inventory follows the 54 top cells. See superdoc/features/gui.md.
 */
abstract class CellMenu extends AbstractContainerMenu {
	static final int COLS = 9;
	static final int ROWS = 6;
	static final int TOP = COLS * ROWS;

	protected Cell[] cells = new Cell[TOP];

	CellMenu(int id, Inventory inv) {
		super(MenuType.GENERIC_9x6, id);
		SimpleContainer dummy = new SimpleContainer(TOP); // never read: every ViewSlot overrides what a Slot does with it
		for (int cell = 0; cell < TOP; cell++) addSlot(new ViewSlot(dummy, cell, 8 + (cell % COLS) * 18, 18 + (cell / COLS) * 18));
		addStandardInventorySlots(inv, 8, 18 + ROWS * 18 + 13);
	}

	/** The cell currently at a top slot (tests and views). */
	Cell cell(int index) {
		return cells[index];
	}

	/** True to swallow a control click (a repeated click within the same tick). */
	protected boolean debounced(int slotId, int button, ContainerInput input) {
		return false;
	}

	/** A click on a {@link Cell.Store}: return true when handled (nothing else may happen), false to fall through to vanilla. */
	protected boolean storeClick(Cell.Store s, int button, ContainerInput input, Player player) {
		return false;
	}

	/** Called after a click was passed on to vanilla. */
	protected void afterVanillaClick() {}

	/**
	 * Icon cells (controls, labels, filler) never move items: PICKUP / QUICK_MOVE run the control, every other input
	 * on them (CLONE would copy the icon for creative players, SWAP / THROW / PICKUP_ALL) is dropped. QUICK_CRAFT is always
	 * passed on, swallowing it would corrupt the drag state (the slots refuse placement anyway).
	 */
	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (slotId >= 0 && slotId < TOP && input != ContainerInput.QUICK_CRAFT) {
			Cell c = cells[slotId];
			if (c instanceof Cell.Icon icon) {
				if (icon.control() != null && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)
					&& player instanceof ServerPlayer sp && stillValid(sp) && !debounced(slotId, button, input)) {
					icon.control().click(sp, button, input);
				}
				return;
			}
			if (c instanceof Cell.Store s && storeClick(s, button, input, player)) return;
		}
		super.clicked(slotId, button, input, player);
		afterVanillaClick();
	}

	/**
	 * One of the 54 top slots. Every Slot behaviour routes to the cell of the current view; the backing container is
	 * a dummy that is never read. A display copy is only ever returned from {@code getItem}, never stored.
	 */
	final class ViewSlot extends Slot {
		final int cell;

		ViewSlot(Container dummy, int cell, int x, int y) {
			super(dummy, cell, x, y);
			this.cell = cell;
		}

		@Override
		public ItemStack getItem() {
			Cell c = cells[cell];
			return c instanceof Cell.Icon i ? i.stack() : ((Cell.Store) c).display();
		}

		@Override
		public void set(ItemStack stack) {
			if (cells[cell] instanceof Cell.Store s) s.set(stack);
		}

		@Override
		public ItemStack remove(int amount) {
			return cells[cell] instanceof Cell.Store s ? s.remove(amount) : ItemStack.EMPTY;
		}

		@Override
		public void setChanged() {
			if (cells[cell] instanceof Cell.Store s) s.changed();
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return cells[cell] instanceof Cell.Store s && s.mayPlace(stack);
		}

		@Override
		public boolean mayPickup(Player player) {
			return cells[cell] instanceof Cell.Store s && s.mayPickup();
		}

		@Override
		public int getMaxStackSize() {
			return cells[cell] instanceof Cell.Store s ? s.maxStack() : 64;
		}
	}
}
