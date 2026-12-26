package dev.forge;

import static dev.forge.ForgePlugin.plain;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Silent. The item only carries a random id; its targets are kept on the server. */
class NullTotem implements Listener {
    private final ForgePlugin plugin;
    private final NamespacedKey key;
    private final File file;
    private final YamlConfiguration store;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<UUID> voided = new HashSet<>();

    NullTotem(ForgePlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "null_id");
        file = new File(plugin.getDataFolder(), "nulls.yml");
        store = YamlConfiguration.loadConfiguration(file);
    }

    private String id(ItemStack item) {
        if (item == null || item.isEmpty() || item.getType() != Material.TOTEM_OF_UNDYING) return null;
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    /** Makes a totem null, or normal again, to match its Curse of Vanishing. */
    void update(ItemStack item) {
        if (item.getType() != Material.TOTEM_OF_UNDYING) return;
        boolean cursed = item.getEnchantmentLevel(Enchantment.VANISHING_CURSE) > 0;
        boolean isNull = id(item) != null;
        if (cursed == isNull) return;
        ItemMeta meta = item.getItemMeta();
        if (cursed) {
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, UUID.randomUUID().toString());
            meta.displayName(plain("Totem of Null", NamedTextColor.DARK_PURPLE));
        } else {
            meta.getPersistentDataContainer().remove(key);
            meta.displayName(null);
        }
        item.setItemMeta(meta);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRightClick(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Action action = event.getAction();
        String id = id(event.getItem());
        if (id == null || (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)
                || event.getHand() != EquipmentSlot.HAND || event.useItemInHand() == Event.Result.DENY
                || !player.hasPermission("nulltotem.use")) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block != null && block.getType().isInteractable() && !player.isSneaking()) return;
        event.setCancelled(true);
        open(player, id);
    }

    private static DialogInput field(String name, String label) {
        return DialogInput.text(name, Component.text(label)).initial("").maxLength(200).width(300).build();
    }

    /** The boxes always start empty, so saved targets stay hidden. */
    private void open(Player player, String id) {
        DialogAction save = DialogAction.customClick((view, audience) -> {
            String teams = view.getText("teams");
            String mobs = view.getText("mobs");
            String players = view.getText("players");
            Bukkit.getScheduler().runTask(plugin, () -> save(player, id, teams, mobs, players));
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build());

        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Totem of Null"))
                        .body(List.of(DialogBody.plainMessage(Component.text("Saved targets are hidden. "
                                + "Saving replaces them. All boxes empty changes nothing."))))
                        .inputs(List.of(field("teams", "Team names"), field("mobs", "Mobs"),
                                field("players", "Players")))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(Component.text("Save")).action(save).build(),
                        ActionButton.builder(Component.text("Cancel")).build()))));
    }

    private static boolean knownMob(String name) {
        for (EntityType type : EntityType.values()) {
            if (type != EntityType.UNKNOWN && type.getKey().getKey().equals(name)) return true;
        }
        return false;
    }

    private void save(Player player, String id, String teams, String mobs, String players) {
        List<String> targets = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        for (String name : (teams == null ? "" : teams).split("[,\\s]+")) {
            if (name.isEmpty()) continue;
            if (name.matches("[A-Za-z0-9_.\\-]+")) {
                targets.add("team:" + name);
                targets.add("vexbot:" + name);
            } else {
                bad.add(name);
            }
        }
        for (String raw : (mobs == null ? "" : mobs).split(",")) {
            String name = raw.trim().toLowerCase().replace(' ', '_');
            if (name.isEmpty()) continue;
            if (knownMob(name)) targets.add("mob:" + name);
            else bad.add(raw.trim());
        }
        for (String name : (players == null ? "" : players).split("[,\\s]+")) {
            if (name.isEmpty()) continue;
            if (name.matches("[A-Za-z0-9_.\\-]+")) targets.add("player:" + name);
            else bad.add(name);
        }
        // only problems are reported
        if (!bad.isEmpty()) player.sendMessage("Skipped: " + String.join(", ", bad));
        if (targets.isEmpty()) return;
        store.set(id, String.join(" ", targets));
        try {
            store.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save nulls.yml: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPop(EntityResurrectEvent event) {
        LivingEntity holder = event.getEntity();
        EquipmentSlot hand = event.getHand();
        if (hand == null || holder.getEquipment() == null) return;
        String id = id(holder.getEquipment().getItem(hand));
        if (id == null) return;
        String targets = store.getString(id);
        if (targets == null) return;
        if (holder instanceof Player player && !player.hasPermission("nulltotem.use")) return;

        long now = System.currentTimeMillis();
        if (now < cooldowns.getOrDefault(holder.getUniqueId(), 0L)) return;
        cooldowns.put(holder.getUniqueId(), now + plugin.getConfig().getInt("cooldown-seconds") * 1000L);

        Location origin = holder.getLocation();
        Bukkit.getScheduler().runTask(plugin, () -> banish(holder, origin, targets.split(" ")));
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
                    double radius = plugin.getConfig().getDouble("mob-radius");
                    for (Entity e : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
                        if (!(e instanceof Player) && e instanceof LivingEntity living
                                && e.getType().getKey().getKey().equals(name)) {
                            send(holder, living);
                        }
                    }
                }
                case "vexbot" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                        plugin.getConfig().getString("vexbot-command", "")
                                .replace("{team}", name)
                                .replace("{x}", String.valueOf(origin.getBlockX()))
                                .replace("{y}", String.valueOf(origin.getWorld().getMinHeight() - 70))
                                .replace("{z}", String.valueOf(origin.getBlockZ())));
                default -> {
                }
            }
        }
    }

    private void send(LivingEntity holder, LivingEntity target) {
        if (target == null || target.equals(holder) || target.isDead()) return;
        if (target instanceof Player player) {
            if (player.hasPermission("nulltotem.immune") || player.getGameMode() == GameMode.CREATIVE
                    || player.getGameMode() == GameMode.SPECTATOR) {
                return;
            }
            // no death message for this one; forgotten after 30 seconds if they survive
            UUID uuid = player.getUniqueId();
            voided.add(uuid);
            Bukkit.getScheduler().runTaskLater(plugin, () -> voided.remove(uuid), 600);
        }
        target.leaveVehicle();
        target.eject();
        Location spot = target.getLocation();
        spot.setY(target.getWorld().getMinHeight() - 70);
        target.teleport(spot);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        if (voided.remove(event.getEntity().getUniqueId())) event.deathMessage(null);
    }
}
