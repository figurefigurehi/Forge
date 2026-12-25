package dev.forge;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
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
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public class ForgePlugin extends JavaPlugin implements Listener {
    private static final int INPUT = 49, CLEAR = 45, HELP = 53;

    private final List<Enchantment> enchantments = new ArrayList<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private NamespacedKey nullKey;

    /** The forge window. */
    private static class Menu implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        nullKey = new NamespacedKey(this, "null_targets");
        RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).forEach(enchantments::add);
        enchantments.sort(Comparator.comparing(e -> e.getKey().getKey()));
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Menu) player.closeInventory();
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

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack button(Material type, Component name, Component... lore) {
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
    }

    /** Turns a totem into a Totem of Null, or back, to match its Curse of Vanishing. */
    private void updateTotem(Player player, ItemStack item) {
        if (item.getType() != Material.TOTEM_OF_UNDYING) return;
        boolean cursed = item.getEnchantmentLevel(Enchantment.VANISHING_CURSE) > 0;
        ItemMeta meta = item.getItemMeta();
        boolean isNull = meta.getPersistentDataContainer().has(nullKey, PersistentDataType.STRING);
        if (cursed && !isNull) {
            meta.getPersistentDataContainer().set(nullKey, PersistentDataType.STRING, "");
            meta.displayName(plain("Totem of Null", NamedTextColor.DARK_PURPLE));
            meta.lore(List.of(plain("Right-click to choose targets", NamedTextColor.GRAY)));
            player.playSound(player.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.4f);
            player.sendMessage(plain("A Totem of Null is born. Right-click with it to choose targets",
                    NamedTextColor.DARK_PURPLE));
        } else if (!cursed && isNull) {
            meta.getPersistentDataContainer().remove(nullKey);
            meta.displayName(null);
            meta.lore(null);
        }
        item.setItemMeta(meta);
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
            top.setItem(INPUT, clicked.clone());
            event.getClickedInventory().setItem(event.getSlot(), input);
        } else {
            if (input == null || input.isEmpty()) return;
            int slot = event.getRawSlot();
            ItemStack item = input.clone();
            if (slot == INPUT) {
                if (!player.getInventory().addItem(item).isEmpty()) return; // inventory full
                top.setItem(INPUT, null);
            } else if (slot == CLEAR) {
                for (Enchantment e : enchantments) setLevel(item, e, 0);
                updateTotem(player, item);
                top.setItem(INPUT, item);
            } else if (slot >= 0 && slot < Math.min(45, enchantments.size())) {
                Enchantment e = enchantments.get(slot);
                int level = level(item, e);
                if (event.isShiftClick()) level = max(e);
                else if (event.isRightClick()) level--;
                else level = Math.min(max(e), level + 1);
                setLevel(item, e, level);
                updateTotem(player, item);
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
            player.getWorld().dropItemNaturally(player.getLocation(), item);
        } else {
            player.getInventory().addItem(item).values()
                    .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        }
    }

    // ---------------- Totem of Null ----------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPop(EntityResurrectEvent event) {
        LivingEntity holder = event.getEntity();
        EquipmentSlot hand = event.getHand();
        if (hand == null || holder.getEquipment() == null) return;
        ItemStack totem = holder.getEquipment().getItem(hand);
        if (totem.isEmpty()) return;
        String targets = totem.getItemMeta().getPersistentDataContainer().get(nullKey, PersistentDataType.STRING);
        if (targets == null || targets.isBlank()) return;
        if (holder instanceof Player player && !player.hasPermission("nulltotem.use")) return;

        long now = System.currentTimeMillis();
        if (now < cooldowns.getOrDefault(holder.getUniqueId(), 0L)) return;
        cooldowns.put(holder.getUniqueId(), now + getConfig().getInt("cooldown-seconds") * 1000L);

        Location origin = holder.getLocation();
        Bukkit.getScheduler().runTask(this, () -> banish(holder, origin, targets.split(" ")));
    }

    private void banish(LivingEntity holder, Location origin, String[] targets) {
        for (String target : targets) {
            String[] split = target.split(":", 2);
            if (split.length != 2) continue;
            String name = split[1];
            switch (split[0]) {
                case "player" -> send(holder, Bukkit.getPlayerExact(name));
                case "team" -> {
                    org.bukkit.scoreboard.Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(name);
                    if (team == null) continue;
                    for (String entry : team.getEntries()) send(holder, Bukkit.getPlayerExact(entry));
                }
                case "mob" -> {
                    double radius = getConfig().getDouble("mob-radius");
                    for (Entity e : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
                        if (!(e instanceof Player) && e instanceof LivingEntity living
                                && e.getType().getKey().getKey().equals(name)) {
                            send(holder, living);
                        }
                    }
                }
                case "vexbot" -> {
                    // only safe characters can reach the console command
                    if (!name.matches("[A-Za-z0-9_.\\-]+")) continue;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), getConfig().getString("vexbot-command", "")
                            .replace("{team}", name)
                            .replace("{x}", String.valueOf(origin.getBlockX()))
                            .replace("{y}", String.valueOf(origin.getWorld().getMinHeight() - 70))
                            .replace("{z}", String.valueOf(origin.getBlockZ())));
                }
                default -> {
                }
            }
        }
        origin.getWorld().spawnParticle(Particle.REVERSE_PORTAL, origin.clone().add(0, 1, 0), 300, 0.5, 1, 0.5, 0.2);
        origin.getWorld().playSound(origin, Sound.ENTITY_ENDERMAN_TELEPORT, 2f, 0.4f);
        if (getConfig().getBoolean("broadcast")) {
            Bukkit.broadcast(plain(holder.getName() + "'s Totem of Null tore open the void!",
                    NamedTextColor.DARK_PURPLE));
        }
    }

    private void send(LivingEntity holder, LivingEntity target) {
        if (target == null || target.equals(holder) || target.isDead()) return;
        if (target instanceof Player player && (player.hasPermission("nulltotem.immune")
                || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR)) {
            return;
        }
        target.getWorld().strikeLightningEffect(target.getLocation());
        target.leaveVehicle();
        target.eject();
        Location voidSpot = target.getLocation();
        voidSpot.setY(target.getWorld().getMinHeight() - 70);
        target.teleport(voidSpot);
    }

    // ---------------- the target window ----------------

    private boolean isNullTotem(ItemStack item) {
        return item.getType() == Material.TOTEM_OF_UNDYING
                && item.getItemMeta().getPersistentDataContainer().has(nullKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTotemClick(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Action action = event.getAction();
        ItemStack item = event.getItem();
        if ((action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)
                || event.getHand() != EquipmentSlot.HAND || item == null || !isNullTotem(item)
                || event.useItemInHand() == Event.Result.DENY || !player.hasPermission("nulltotem.use")) {
            return;
        }
        Block block = event.getClickedBlock();
        // chests, doors and so on still work unless you sneak
        if (block != null && block.getType().isInteractable() && !player.isSneaking()) return;
        event.setCancelled(true);
        openTargets(player, item);
    }

    /** The names already saved for one kind of target. */
    private String saved(ItemStack totem, String kind) {
        String all = totem.getItemMeta().getPersistentDataContainer().get(nullKey, PersistentDataType.STRING);
        List<String> names = new ArrayList<>();
        for (String entry : all.split(" ")) {
            if (entry.startsWith(kind + ":")) names.add(entry.substring(kind.length() + 1));
        }
        return String.join(", ", names);
    }

    private static DialogInput field(String key, String label, String value) {
        return DialogInput.text(key, Component.text(label)).initial(value).maxLength(200).width(300).build();
    }

    private void openTargets(Player player, ItemStack totem) {
        DialogAction save = DialogAction.customClick((view, audience) -> {
            String teams = view.getText("teams");
            String mobs = view.getText("mobs");
            String players = view.getText("players");
            Bukkit.getScheduler().runTask(this, () -> saveTargets(player, teams, mobs, players));
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build());

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Totem of Null"))
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "Separate several names with commas. Leave a box empty to skip it."))))
                        .inputs(List.of(
                                field("teams", "Team names", saved(totem, "team")),
                                field("mobs", "Mobs", saved(totem, "mob")),
                                field("players", "Players", saved(totem, "player"))))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(Component.text("Save")).action(save).build(),
                        ActionButton.builder(Component.text("Cancel")).build()))));
    }

    private void saveTargets(Player player, String teams, String mobs, String players) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!isNullTotem(held)) {
            player.sendMessage("Keep the Totem of Null in your hand while saving.");
            return;
        }
        List<String> targets = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        for (String name : (teams == null ? "" : teams).split("[,\\s]+")) {
            if (name.isEmpty()) continue;
            if (!name.matches("[A-Za-z0-9_.\\-]+")) {
                bad.add(name);
                continue;
            }
            targets.add("team:" + name);   // normal Minecraft team
            targets.add("vexbot:" + name); // VexBot team of the same name
            shown.add("team " + name);
        }
                for (String raw : (mobs == null ? "" : mobs).split(",")) {
            String name = raw.trim().toLowerCase().replace(' ', '_');
            if (name.isEmpty()) continue;
            boolean known = false;
            for (org.bukkit.entity.EntityType type : org.bukkit.entity.EntityType.values()) {
                if (type != org.bukkit.entity.EntityType.UNKNOWN && type.getKey().getKey().equals(name)) known = true;
            }
            if (!known) {
                bad.add(raw.trim());
                continue;
            }
            targets.add("mob:" + name);
            shown.add(name);
        }
        for (String name : (players == null ? "" : players).split("[,\\s]+")) {
            if (name.isEmpty()) continue;
            if (!name.matches("[A-Za-z0-9_.\\-]+")) {
                bad.add(name);
                continue;
            }
            targets.add("player:" + name);
            shown.add(name);
        }
        ItemMeta meta = held.getItemMeta();
        meta.getPersistentDataContainer().set(nullKey, PersistentDataType.STRING, String.join(" ", targets));
        meta.lore(List.of(plain(shown.isEmpty() ? "Right-click to choose targets"
                : "Sends to the void: " + String.join(", ", shown), NamedTextColor.GRAY)));
        held.setItemMeta(meta);
        player.sendMessage(bad.isEmpty() ? "Totem saved." : "Saved, but skipped: " + String.join(", ", bad));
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
