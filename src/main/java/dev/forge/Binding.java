package dev.forge;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Curse of Binding II: once placed in a slot or picked up, the item stays until death or the forge. */
class Binding implements Listener {
    private final ForgePlugin plugin;

    Binding(ForgePlugin plugin) {
        this.plugin = plugin;
    }

    private static NamespacedKey key(ForgePlugin plugin) {
        return new NamespacedKey(plugin, "locked");
    }

    static boolean locked(ForgePlugin plugin, ItemStack item) {
        return item != null && !item.isEmpty()
                && item.getItemMeta().getPersistentDataContainer().has(key(plugin), PersistentDataType.BYTE);
    }

    boolean isLocked(ItemStack item) {
        return locked(plugin, item);
    }

    private boolean waiting(ItemStack item) {
        return item != null && !item.isEmpty() && item.getEnchantmentLevel(Enchantment.BINDING_CURSE) >= 2
                && !isLocked(item);
    }

    private void lock(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key(plugin), PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
    }

    void unlock(ItemStack item) {
        if (!isLocked(item)) return;
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().remove(key(plugin));
        item.setItemMeta(meta);
    }

    /** Locks bound items that land in a slot they weren't in before this click. */
    private void watch(Player player) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        ItemStack[] before = player.getInventory().getContents();
        boolean[] had = new boolean[before.length];
        for (int i = 0; i < before.length; i++) had[i] = waiting(before[i]);
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (int i = 0; i < had.length; i++) {
                ItemStack item = player.getInventory().getItem(i);
                if (!had[i] && waiting(item)) {
                    lock(item);
                    player.getInventory().setItem(i, item);
                }
            }
        });
    }

    private static boolean forgeWindow(Object holder) {
        return holder instanceof ForgePlugin.Menu || holder instanceof SnatchBow.Menu;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
                || forgeWindow(event.getView().getTopInventory().getHolder())) {
            return;
        }
        boolean blocked = isLocked(event.getCurrentItem())
                || (event.getClick() == ClickType.NUMBER_KEY
                        && isLocked(player.getInventory().getItem(event.getHotbarButton())))
                || (event.getClick() == ClickType.SWAP_OFFHAND
                        && isLocked(player.getInventory().getItemInOffHand()));
        if (blocked) event.setCancelled(true);
        else watch(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) watch(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        ItemStack item = event.getItem().getItemStack();
        if (!waiting(item)) return;
        lock(item);
        event.getItem().setItemStack(item);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isLocked(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (isLocked(event.getMainHandItem()) || isLocked(event.getOffHandItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isLocked(event.getItemInHand())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent event) {
        if (isLocked(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (isLocked(event.getPlayerItem())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent event) {
        if (isLocked(event.getPlayer().getInventory().getItem(event.getHand()))) event.setCancelled(true);
    }

    /** Stops right-click armor swapping from moving a locked piece. */
    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null || !event.getAction().isRightClick()) return;
        EquipmentSlot slot = item.getType().getEquipmentSlot();
        if (slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST && slot != EquipmentSlot.LEGS
                && slot != EquipmentSlot.FEET) {
            return;
        }
        if (isLocked(item) || isLocked(event.getPlayer().getInventory().getItem(slot))) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().forEach(this::unlock);
        if (event.getKeepInventory()) {
            ItemStack[] items = event.getEntity().getInventory().getContents();
            for (ItemStack item : items) {
                if (item != null) unlock(item);
            }
            event.getEntity().getInventory().setContents(items);
        }
    }
}
