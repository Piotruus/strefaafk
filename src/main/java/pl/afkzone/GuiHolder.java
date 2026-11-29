package pl.afkzone;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public class GuiHolder implements InventoryHolder {
    public enum Type { MAIN, INFO }

    public final Type type;
    private Inventory inventory;

    public GuiHolder(Type type) { this.type = type; }

    public void setInventory(Inventory inventory) { this.inventory = inventory; }

    @Override
    public Inventory getInventory() { return inventory; }
}
