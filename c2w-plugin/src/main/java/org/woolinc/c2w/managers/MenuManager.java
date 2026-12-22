package org.woolinc.c2w.managers;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitScheduler;
import org.jspecify.annotations.NonNull;
import org.woolinc.c2w.C2W;
import org.woolinc.c2w.eventing.EventBus;

import java.util.HashMap;
import java.util.HashSet;
import java.util.function.Function;

public class MenuManager {

    private final C2W plugin;
    private final PluginCommand command;
    private final IServerManager serverManager;
    private final BukkitScheduler bukkitScheduler;

    private final HashSet<Inventory> knownInventories = new HashSet<>();
    private final HashMap<ItemStack, Function<Player, Boolean>> itemActions = new HashMap<>();

    private final Inventory testInventory;



    public MenuManager(C2W plugin, IServerManager serverManager, EventBus eventBus, BukkitScheduler scheduler){
        this.plugin = plugin;
        bukkitScheduler = scheduler;

        command = plugin.getCommand("C2W");
        assert command != null;
        command.setExecutor(new Executor(this));

        this.serverManager = serverManager;

        var testItem = createActionItem("Test", Material.BLACK_WOOL, this::testItemAction);
        testInventory = Bukkit.createInventory(
                null,
                54,
                "C2W control"
        );
        knownInventories.add(testInventory);

        testInventory.setItem(15, testItem);

        eventBus.registerMinecraftEventListener(InventoryClickEvent.class, this::onInventoryClick);
    }

    private ItemStack createActionItem(String name, Material type, Function<Player, Boolean> action){
        var item = new ItemStack(type, 1);
        ItemMeta meta = item.getItemMeta();
        assert meta != null;
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        itemActions.put(item, action);
        return item;
    }

    private boolean testItemAction(Player player){
        player.closeInventory();

        return true;
    }

    private void onInventoryClose(InventoryCloseEvent inventoryCloseEvent){

    }

    private void onInventoryClick(InventoryClickEvent inventoryClickEvent){
        var inventory = inventoryClickEvent.getInventory();

        if (!knownInventories.contains(inventory)) return;

        var item = inventoryClickEvent.getCurrentItem();
        if (!itemActions.containsKey(item)) return;

        if (!(inventoryClickEvent.getView().getPlayer() instanceof Player player)) return;

        inventoryClickEvent.setCancelled(true);

        bukkitScheduler.runTask(plugin, () -> itemActions.get(item).apply(player));
    }

    private boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
         if (!(sender instanceof Player player)){
             return false;
         }

        player.openInventory(testInventory);

        return true;
    }

    private class Executor implements CommandExecutor{

        private final MenuManager menu;

        public Executor(MenuManager menu){
            this.menu = menu;
        }

        @Override
        public boolean onCommand(
                @NonNull CommandSender sender,
                @NonNull Command command,
                @NonNull String label, String
                @NonNull [] args) {
            return menu.onCommand(sender, command, label, args);
        }
    }
}
