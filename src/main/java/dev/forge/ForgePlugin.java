package dev.forge;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

public class ForgePlugin extends JavaPlugin implements Listener {
    private static final int INPUT = 49, CLEAR = 45, BOW = 47, HELP = 53;

    private final List<Enchantment> enchantments = new ArrayList<>();
    private NullTotem totem;
    private SnatchBow bow;
    private Binding binding;

    /** The forge window. */
    static class Menu implements InventoryHolder {
        Inventory inventory;
        int origin = -1; // the player slot the item in the forge came from

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        totem = new NullTotem(this);
        bow = new SnatchBow(this);
        binding = new Binding(this);
        RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).forEach(enchantments::add);
        enchantments.sort(Comparator.comparing(e -> e.getKey().getKey()));
        for (Listener listener : new Listener[] {this, totem, bow, binding}) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Object holder = player.getOpenInventory().getTopInventory().getHolder();
            if (holder instanceof Menu || holder instanceof SnatchBow.Menu) player.closeInventory();
        }
    }

    // ---------------- the forge ----------------

    private boolean isForge(Block anvil) {
        if (!Tag.ANVIL.isTagged(anvil.getType())) return false;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (anvil.getRelative(x, -1, z).getType() != Material.NETHERITE_BLOCK) return false;
            }
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Player player = event.getPlayer();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || block == null || player.isSneaking() || event.useInteractedBlock() == Event.Result.DENY
                || !player.hasPermission("forge.use") || !isForge(block)) {
            return;
        }
        event.setCancelled(true);
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("The Forge", NamedTextColor.DARK_RED));
        refresh(menu.inventory);
        player.openInventory(menu.inventory);
        player.playSound(block.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.6f, 0.6f);
    }

    @EventHandler
    public void onAnvilDamage(AnvilDamagedEvent event) {
        Location at = event.getInventory().getLocation();
        if (at != null && isForge(at.getBlock())) event.setCancelled(true);
    }

    static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack button(Material type, Component name, Component... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        meta.lore(List.of(lore));
        item.setItemMeta(meta);
        return item;
    }

    private static int level(ItemStack item, Enchantment enchantment) {
        if (item == null || item.isEmpty()) return 0;
        if (item.getItemMeta() instanceof EnchantmentStorageMeta book) return book.getStoredEnchantLevel(enchantment);
        return item.getEnchantmentLevel(enchantment);
    }

    private int max(Enchantment enchantment) {
        if (enchantment.equals(Enchantment.BINDING_CURSE)) return 2;
        int configured = getConfig().getInt("max-level");
        return configured <= 0 ? enchantment.getMaxLevel() : Math.min(255, configured);
    }

    private void refresh(Inventory menu) {
        ItemStack input = menu.getItem(INPUT);
        for (int i = 0; i < Math.min(45, enchantments.size()); i++) {
            Enchantment e = enchantments.get(i);
            int level = level(input, e);
            menu.setItem(i, button(level > 0 ? Material.ENCHANTED_BOOK : Material.BOOK,
                    e.displayName(max(e)).decoration(TextDecoration.ITALIC, false),
                    plain("Current level: " + level, level > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                    plain("Left-click +1, right-click -1", NamedTextColor.DARK_GRAY),
                    plain("Shift-click for max", NamedTextColor.DARK_GRAY)));
        }
        menu.setItem(CLEAR, button(Material.BARRIER, plain("Remove all enchantments", NamedTextColor.RED)));
        boolean canSnatch = input != null && input.getType() == Material.BOW && !bow.isSnatchBow(input);
        menu.setItem(BOW, canSnatch ? button(Material.BOW, plain("Make Snatching Bow", NamedTextColor.GOLD),
                plain("10 shots. Hit a player to take an item.", NamedTextColor.GRAY)) : null);
        menu.setItem(HELP, button(Material.OAK_SIGN, plain("How to use", NamedTextColor.YELLOW),
                plain("Click an item in your inventory to put it in", NamedTextColor.GRAY),
                plain("the empty slot below, then pick enchantments.", NamedTextColor.GRAY),
                plain("Totem + Curse of Vanishing = ???", NamedTextColor.DARK_PURPLE)));
    }

    private void setLevel(ItemStack item, Enchantment enchantment, int level) {
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof EnchantmentStorageMeta book) {
            if (level <= 0) book.removeStoredEnchant(enchantment);
            else book.addStoredEnchant(enchantment, level, true);
        } else if (level <= 0) {
            meta.removeEnchant(enchantment);
        } else {
            meta.addEnchant(enchantment, level, true); // true: conflicts and any item are fine
        }
        item.setItemMeta(meta);
        if (enchantment.equals(Enchantment.BINDING_CURSE) && level < 2) binding.unlock(item);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true); // everything is moved by hand below, so nothing can be duplicated
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() == null) return;
        Inventory top = menu.inventory;
        ItemStack input = top.getItem(INPUT);
        ItemStack clicked = event.getCurrentItem();

        if (event.getClickedInventory() != top) {
            if (clicked == null || clicked.isEmpty()) return;
            ItemStack taken = clicked.clone();
            int from = event.getSlot();
            event.getClickedInventory().setItem(from, null);
            if (input != null && !input.isEmpty()) {
                top.setItem(INPUT, null);
                giveBack(player, menu, input);
            }
            top.setItem(INPUT, taken);
            menu.origin = from;
        } else {
            if (input == null || input.isEmpty()) return;
            int slot = event.getRawSlot();
            ItemStack item = input.clone();
            if (slot == INPUT) {
                top.setItem(INPUT, null);
                giveBack(player, menu, item);
            } else if (slot == CLEAR) {
                for (Enchantment e : enchantments) setLevel(item, e, 0);
                totem.update(item);
                top.setItem(INPUT, item);
            } else if (slot == BOW) {
                if (item.getType() != Material.BOW || bow.isSnatchBow(item)) return;
                bow.make(item);
                top.setItem(INPUT, item);
            } else if (slot >= 0 && slot < Math.min(45, enchantments.size())) {
                Enchantment e = enchantments.get(slot);
                int level = level(item, e);
                if (event.isShiftClick()) level = max(e);
                else if (event.isRightClick()) level--;
                else level = Math.min(max(e), level + 1);
                setLevel(item, e, level);
                totem.update(item);
                top.setItem(INPUT, item);
                player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.7f, 1f);
            }
        }
        refresh(top);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu menu)
                || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        ItemStack item = menu.inventory.getItem(INPUT);
        if (item == null || item.isEmpty()) return;
        menu.inventory.setItem(INPUT, null);
        if (player.isDead()) {
            binding.unlock(item);
            player.getWorld().dropItemNaturally(player.getLocation(), item);
        } else {
            giveBack(player, menu, item);
        }
    }

    /** A still-locked item goes back to exactly where it was; anything else goes anywhere free. */
    private void giveBack(Player player, Menu menu, ItemStack item) {
        ItemStack displaced = null;
        if (binding.isLocked(item) && menu.origin >= 0) {
            displaced = player.getInventory().getItem(menu.origin);
            player.getInventory().setItem(menu.origin, item);
        } else {
            displaced = item;
        }
        if (displaced != null && !displaced.isEmpty()) {
            player.getInventory().addItem(displaced).values()
                    .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload") && sender.hasPermission("forge.admin")) {
            reloadConfig();
            sender.sendMessage("Forge config reloaded.");
        } else {
            sender.sendMessage("Put a 3x3 floor of netherite blocks, an anvil on the middle one, and right-click "
                    + "it. Sneak to use it as a normal anvil.");
        }
        return true;
    }
}
