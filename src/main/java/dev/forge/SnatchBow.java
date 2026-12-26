package dev.forge;

import static dev.forge.ForgePlugin.plain;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerItemMendEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;

class SnatchBow implements Listener {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    static class Menu implements InventoryHolder {
        Inventory inventory;
        Player target;
        final ItemStack[] shown = new ItemStack[SLOTS.length];

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final ForgePlugin plugin;
    private final NamespacedKey key;

    SnatchBow(ForgePlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "snatch");
    }

    boolean isSnatchBow(ItemStack item) {
        return item != null && !item.isEmpty() && item.getType() == Material.BOW
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    void make(ItemStack item) {
        Damageable meta = (Damageable) item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        meta.displayName(plain("Snatching Bow", NamedTextColor.GOLD));
        meta.setMaxDamage(10);
        meta.setDamage(0);
        item.setItemMeta(meta);
    }

    // exactly 10 shots: Unbreaking and Mending don't stretch it
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onWear(PlayerItemDamageEvent event) {
        if (isSnatchBow(event.getItem())) {
            event.setCancelled(false);
            event.setDamage(1);
        }
    }

    @EventHandler
    public void onMend(PlayerItemMendEvent event) {
        if (isSnatchBow(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        ItemStack bow = event.getBow();
        if (!(event.getEntity() instanceof Player) || !isSnatchBow(bow)) return;
        boolean last = ((Damageable) bow.getItemMeta()).getDamage() >= 9;
        if (plugin.getConfig().getString("snatch-on", "every-hit").equals("last-shot") && !last) return;
        event.getProjectile().getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof AbstractArrow arrow) || !(event.getEntity() instanceof Player target)
                || !(arrow.getShooter() instanceof Player shooter) || shooter.equals(target)
                || event.getFinalDamage() <= 0
                || !arrow.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) {
            return;
        }
        arrow.getPersistentDataContainer().remove(key); // one snatch per arrow
        Bukkit.getScheduler().runTask(plugin, () -> open(shooter, target));
    }

    private void open(Player shooter, Player target) {
        if (!shooter.isOnline() || shooter.isDead() || !target.isOnline() || target.isDead()) return;
        Menu menu = new Menu();
        menu.target = target;
        menu.inventory = Bukkit.createInventory(menu, 9, Component.text("Snatch from " + target.getName()));
        boolean any = false;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack item = target.getInventory().getItem(SLOTS[i]);
            // items locked by Curse of Binding II can't be taken
            if (item == null || item.isEmpty() || Binding.locked(plugin, item)) continue;
            menu.shown[i] = item.clone();
            menu.inventory.setItem(i, item.clone());
            any = true;
        }
        if (!any) return;
        shooter.openInventory(menu.inventory);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (shooter.getOpenInventory().getTopInventory().getHolder() == menu) shooter.closeInventory();
        }, 300); // 15 seconds to choose
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (!(event.getWhoClicked() instanceof Player shooter) || slot < 0 || slot >= SLOTS.length
                || menu.shown[slot] == null) {
            return;
        }
        ItemStack wanted = menu.shown[slot];
        menu.shown[slot] = null;
        Player target = menu.target;
        if (target.isOnline() && !target.isDead()) {
            ItemStack now = target.getInventory().getItem(SLOTS[slot]);
            // only if they still have it, so nothing can be duplicated
            if (now != null && now.isSimilar(wanted) && !Binding.locked(plugin, now)) {
                ItemStack taken = now.clone();
                target.getInventory().setItem(SLOTS[slot], null);
                shooter.getInventory().addItem(taken).values()
                        .forEach(left -> shooter.getWorld().dropItemNaturally(shooter.getLocation(), left));
            }
        }
        java.util.Arrays.fill(menu.shown, null); // one item only
        Bukkit.getScheduler().runTask(plugin, () -> shooter.closeInventory());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }
}
