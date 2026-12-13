package io.github.dakotaplayz.autominer;

import java.util.*;
import java.util.Comparator;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.*;
import org.bukkit.event.world.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class AutoMiner extends JavaPlugin implements Listener, TabCompleter {
    private NamespacedKey marker, owner, facing, running, charge, recipe, reason;
    private static final ItemStack PICK = new ItemStack(Material.DIAMOND_PICKAXE);
    private static final ItemStack SHOVEL = new ItemStack(Material.DIAMOND_SHOVEL);
    private static final ItemStack AXE = new ItemStack(Material.DIAMOND_AXE);
    private final Set<Block> machines=new LinkedHashSet<>();
    private final Map<Block,String> waiting=new HashMap<>();
    private final Map<Block,MinerMenu> menus=new HashMap<>();
    private int rotation;
    private boolean moving;

    @Override public void onEnable() {
        saveDefaultConfig();
        marker=key("miner");owner=key("owner");facing=key("facing");running=key("running");charge=key("charge");recipe=key("recipe");reason=key("stop_reason");
        Bukkit.getPluginManager().registerEvents(this,this);
        Objects.requireNonNull(getCommand("autominer")).setTabCompleter(this);
        ShapedRecipe craft=new ShapedRecipe(recipe,item());
        craft.shape(" P ","CBC"," F ");
        craft.setIngredient('P',Material.DIAMOND_PICKAXE);
        craft.setIngredient('C',Material.IRON_BLOCK);
        craft.setIngredient('B',Material.BARREL);
        craft.setIngredient('F',Material.FURNACE);
        Bukkit.removeRecipe(recipe);Bukkit.addRecipe(craft);
        for(World w:Bukkit.getWorlds())for(Chunk c:w.getLoadedChunks())scan(c);
        Bukkit.getScheduler().runTaskTimer(this,this::tick,20L,Math.max(10,getConfig().getInt("interval-ticks",40)));
    }
    @Override public void onDisable(){
        for(MinerMenu menu:new ArrayList<>(menus.values()))for(HumanEntity viewer:new ArrayList<>(menu.inventory.getViewers()))viewer.closeInventory();
        menus.clear();Bukkit.removeRecipe(recipe);machines.clear();waiting.clear();
    }
    private NamespacedKey key(String name){return new NamespacedKey(this,name);}
    @SuppressWarnings("deprecation") private ItemStack item(){
        ItemStack stack=new ItemStack(Material.BARREL);
        ItemMeta meta=stack.getItemMeta();meta.setDisplayName("§6AutoMiner");
        meta.setLore(List.of("§7Place on solid ground while facing the tunnel.","§7Right click: storage and start/stop controls","§7Load coal or charcoal. No rails required."));
        meta.getPersistentDataContainer().set(marker,PersistentDataType.BYTE,(byte)1);stack.setItemMeta(meta);return stack;
    }
    private boolean tagged(ItemStack i){return i!=null&&i.hasItemMeta()&&i.getItemMeta().getPersistentDataContainer().has(marker,PersistentDataType.BYTE);}
    private boolean miner(BlockState state){return state instanceof Barrel b&&b.getPersistentDataContainer().has(marker,PersistentDataType.BYTE);}
    private Barrel get(Block b){if(b.getType()!=Material.BARREL)return null;BlockState state=b.getState();return miner(state)?(Barrel)state:null;}
    private boolean legacy(Entity e){return e instanceof StorageMinecart&&e.getPersistentDataContainer().has(marker,PersistentDataType.BYTE);}
    private boolean owns(Player p,PersistentDataHolder holder){return p.getUniqueId().toString().equals(holder.getPersistentDataContainer().get(owner,PersistentDataType.STRING));}
    private boolean active(Barrel b){return b.getPersistentDataContainer().getOrDefault(running,PersistentDataType.BYTE,(byte)0)==1;}
    private void setActive(Barrel b,boolean value){
        Barrel live=get(b.getBlock());if(live==null)return;
        PersistentDataContainer data=live.getPersistentDataContainer();data.set(running,PersistentDataType.BYTE,(byte)(value?1:0));data.remove(reason);
        if(!live.update(false,false))throw new IllegalStateException("Unable to save active state");
        waiting.remove(b.getBlock());
    }
    private void stop(Barrel b,Player p,String message){
        Block block=b.getBlock();Barrel live=get(block);
        if(live!=null){PersistentDataContainer data=live.getPersistentDataContainer();data.set(running,PersistentDataType.BYTE,(byte)0);data.set(reason,PersistentDataType.STRING,message);live.update(false,false);}
        waiting.remove(block);
        if(p!=null)p.sendMessage("§6AutoMiner §7» §e"+message);
    }
    private void waitFor(Block block,Player p,String message){
        if(!message.equals(waiting.put(block,message))&&p!=null)p.sendMessage("§6AutoMiner §7» §eWaiting: "+message+" (resumes automatically)");
    }
    private static BlockFace cardinal(Player p){Vector v=p.getLocation().getDirection();return Math.abs(v.getX())>Math.abs(v.getZ())?(v.getX()>0?BlockFace.EAST:BlockFace.WEST):(v.getZ()>0?BlockFace.SOUTH:BlockFace.NORTH);}
    private static boolean solidFloor(Block b){return b.getType().isSolid()&&!wet(b);}
    private static boolean loaded(World w,int x,int z){return w.isChunkLoaded(x>>4,z>>4);}
    private boolean enabled(World w){return !getConfig().getStringList("disabled-worlds").contains(w.getName());}
    private void scan(Chunk c){for(BlockState state:c.getTileEntities())if(miner(state))machines.add(state.getBlock());}
    @EventHandler public void load(ChunkLoadEvent e){scan(e.getChunk());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void unload(ChunkUnloadEvent e){Chunk c=e.getChunk();machines.removeIf(b->b.getWorld().equals(c.getWorld())&&(b.getX()>>4)==c.getX()&&(b.getZ()>>4)==c.getZ());waiting.keySet().retainAll(machines);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void place(BlockPlaceEvent e){
        if(moving||!tagged(e.getItemInHand()))return;
        Player p=e.getPlayer();Block b=e.getBlockPlaced();
        if(b.getType()!=Material.BARREL||!p.hasPermission("autominer.use")||!enabled(b.getWorld())||b.getY()<=b.getWorld().getMinHeight()||!solidFloor(b.getRelative(BlockFace.DOWN))||spawnProtected(b,p)||!b.getWorld().getWorldBorder().isInside(b.getLocation().add(.5,.5,.5))){e.setCancelled(true);p.sendMessage("§ePlace AutoMiner on solid ground outside protected areas.");return;}
        BlockFace d=cardinal(p);Directional data=(Directional)b.getBlockData();data.setFacing(d.getOppositeFace());b.setBlockData(data,false);
        Barrel barrel=(Barrel)b.getState();barrel.setCustomName("AutoMiner");
        PersistentDataContainer pdc=barrel.getPersistentDataContainer();pdc.set(marker,PersistentDataType.BYTE,(byte)1);pdc.set(owner,PersistentDataType.STRING,p.getUniqueId().toString());pdc.set(facing,PersistentDataType.STRING,d.name());pdc.set(charge,PersistentDataType.INTEGER,0);pdc.set(running,PersistentDataType.BYTE,(byte)0);barrel.update(false,false);
        machines.add(b);p.sendMessage("§6AutoMiner placed facing "+d+". §7Load coal or charcoal and click Start mining in the inventory.");
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEvent e){
        if(e.getAction()!=Action.RIGHT_CLICK_BLOCK||e.getClickedBlock()==null||e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();
        if(tagged(e.getItem())&&e.getItem().getType()==Material.CHEST_MINECART){e.setCancelled(true);p.sendMessage("§eOld AutoMiner item: use /autominer upgrade to convert it to a barrel.");return;}
        Barrel b=get(e.getClickedBlock());if(b==null)return;
        e.setCancelled(true);if(!owns(p,b)||!p.hasPermission("autominer.use")){p.sendMessage("§cThis AutoMiner belongs to another player.");return;}
        if(p.isSneaking()){if(active(b))stop(b,p,"Paused.");else{setActive(b,true);p.sendMessage("§aAutoMiner started.");}}
        else openMenu(p,b);
    }
    @EventHandler(ignoreCancelled=true) public void open(InventoryOpenEvent e){
        if(e.getInventory().getHolder() instanceof Barrel b&&miner(b)){
            // The menu below edits native storage directly. Do not allow an
            // independent vanilla view to change the same inventory.
            e.setCancelled(true);
        }else if(e.getInventory().getHolder() instanceof Entity c&&legacy(c)&&(!(e.getPlayer() instanceof Player p)||!owns(p,c)))e.setCancelled(true);
    }
    private static final class MinerMenu implements InventoryHolder {
        final Block block;
        final UUID player;
        final Inventory inventory;
        MinerMenu(Block block,Player player){
            this.block=block;this.player=player.getUniqueId();
            this.inventory=Bukkit.createInventory(this,36,"AutoMiner");
        }
        @Override public Inventory getInventory(){return inventory;}
    }
    private static boolean empty(ItemStack item){return item==null||item.getType().isAir()||item.getAmount()<=0;}
    private static ItemStack amount(ItemStack item,int count){if(empty(item)||count<=0)return null;ItemStack result=item.clone();result.setAmount(count);return result;}
    @SuppressWarnings("deprecation") private static ItemStack control(Material material,String name,List<String> lore){
        ItemStack item=new ItemStack(material);ItemMeta meta=item.getItemMeta();meta.setDisplayName(name);meta.setLore(lore);item.setItemMeta(meta);return item;
    }
    private void refreshMenu(MinerMenu menu,Barrel barrel){
        ItemStack[] storage=barrel.getInventory().getStorageContents();
        for(int i=0;i<27;i++)menu.inventory.setItem(i,empty(storage[i])?null:storage[i].clone());
        for(int i=27;i<36;i++)menu.inventory.setItem(i,control(Material.GRAY_STAINED_GLASS_PANE," ",List.of()));
        boolean on=active(barrel);
        menu.inventory.setItem(31,control(on?Material.RED_WOOL:Material.LIME_WOOL,on?"§cStop mining":"§aStart mining",List.of(on?"§7Click to stop the AutoMiner.":"§7Click to start and close this inventory.")));
        menu.inventory.setItem(33,control(Material.COAL,"§eFuel status",List.of("§7Remaining powered slices: "+barrel.getPersistentDataContainer().getOrDefault(charge,PersistentDataType.INTEGER,0),"§7Put coal or charcoal in the storage above.")));
    }
    private boolean validMenu(Player p,MinerMenu menu){
        return menus.get(menu.block)==menu&&menu.player.equals(p.getUniqueId())&&p.hasPermission("autominer.use")&&p.getWorld().equals(menu.block.getWorld())&&p.getLocation().distanceSquared(menu.block.getLocation().add(.5,.5,.5))<=36&&loaded(menu.block.getWorld(),menu.block.getX(),menu.block.getZ());
    }
    private void openMenu(Player p,Barrel barrel){
        Block block=barrel.getBlock();
        if(menus.containsKey(block)){p.sendMessage("§eAutoMiner storage is already open.");return;}
        MinerMenu menu=new MinerMenu(block,p);refreshMenu(menu,barrel);menus.put(block,menu);
        InventoryView view=p.openInventory(menu.inventory);
        if(view==null||view.getTopInventory()!=menu.inventory)menus.remove(block,menu);
    }
    @EventHandler public void menuClose(InventoryCloseEvent e){
        if(e.getInventory().getHolder() instanceof MinerMenu menu)menus.remove(menu.block,menu);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void menuDrag(InventoryDragEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof MinerMenu&&e.getRawSlots().stream().anyMatch(slot->slot<36))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void menuClick(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof MinerMenu menu))return;
        if(!(e.getWhoClicked() instanceof Player p)) {e.setCancelled(true);return;}
        if(!validMenu(p,menu)){e.setCancelled(true);Bukkit.getScheduler().runTask(this,()->{if(p.getOpenInventory().getTopInventory()==menu.inventory)p.closeInventory();});return;}
        Barrel barrel=get(menu.block);
        if(barrel==null||!owns(p,barrel)){e.setCancelled(true);Bukkit.getScheduler().runTask(this,()->{if(p.getOpenInventory().getTopInventory()==menu.inventory)p.closeInventory();});return;}
        int raw=e.getRawSlot();
        // Never let vanilla move a display copy or a control item.
        if(e.getAction()==InventoryAction.COLLECT_TO_CURSOR||e.getClick()==ClickType.DOUBLE_CLICK){e.setCancelled(true);return;}
        if(raw<0)return;
        if(raw>=36){
            if(!e.isShiftClick())return;
            e.setCancelled(true);
            if(e.getClickedInventory()!=p.getInventory()||empty(e.getCurrentItem()))return;
            ItemStack stack=e.getCurrentItem().clone();
            Map<Integer,ItemStack> left=barrel.getInventory().addItem(stack);
            e.getClickedInventory().setItem(e.getSlot(),left.get(0));
            refreshMenu(menu,(Barrel)menu.block.getState());return;
        }
        e.setCancelled(true);
        if(raw>=27){
            if(raw==31&&e.getClick().isLeftClick()&&!e.isShiftClick()){
                boolean start=!active(barrel);setActive(barrel,start);
                p.sendMessage(start?"§aAutoMiner started.":"§eAutoMiner paused.");
                if(start)Bukkit.getScheduler().runTask(this,()->{if(p.getOpenInventory().getTopInventory()==menu.inventory)p.closeInventory();});
                else refreshMenu(menu,(Barrel)menu.block.getState());
            }
            return;
        }
        Inventory storage=barrel.getInventory();
        ItemStack stored=storage.getItem(raw),cursor=p.getItemOnCursor();
        if(e.isShiftClick()){
            if(empty(stored))return;
            Map<Integer,ItemStack> left=p.getInventory().addItem(stored.clone());
            storage.setItem(raw,left.get(0));
        }else if(e.getClick()==ClickType.LEFT||e.getClick()==ClickType.RIGHT){
            boolean right=e.getClick()==ClickType.RIGHT;
            if(empty(cursor)){
                if(empty(stored))return;
                int n=right?(stored.getAmount()+1)/2:stored.getAmount();
                storage.setItem(raw,amount(stored,stored.getAmount()-n));p.setItemOnCursor(amount(stored,n));
            }else if(empty(stored)||stored.isSimilar(cursor)){
                int existing=empty(stored)?0:stored.getAmount();
                int n=Math.min(right?1:cursor.getAmount(),Math.max(0,Math.min(cursor.getMaxStackSize(),storage.getMaxStackSize())-existing));
                if(n<=0)return;
                storage.setItem(raw,amount(cursor,existing+n));p.setItemOnCursor(amount(cursor,cursor.getAmount()-n));
            }else{
                if(cursor.getAmount()>Math.min(cursor.getMaxStackSize(),storage.getMaxStackSize()))return;
                storage.setItem(raw,cursor.clone());p.setItemOnCursor(stored.clone());
            }
        }else return;
        refreshMenu(menu,(Barrel)menu.block.getState());
    }
    private boolean protectedInventory(Inventory inventory){InventoryHolder h=inventory.getHolder();return h instanceof Barrel b&&miner(b)||h instanceof Entity e&&legacy(e);}
    @EventHandler(ignoreCancelled=true) public void hopper(InventoryMoveItemEvent e){if(protectedInventory(e.getSource())||protectedInventory(e.getDestination()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){if(get(e.getBlock())!=null){e.setCancelled(true);e.getPlayer().sendMessage("§ePause and empty the machine, then use /autominer dismantle.");}}
    @EventHandler(ignoreCancelled=true) public void explode(EntityExplodeEvent e){e.blockList().removeIf(b->get(b)!=null);}
    @EventHandler(ignoreCancelled=true) public void explode(BlockExplodeEvent e){e.blockList().removeIf(b->get(b)!=null);}
    @EventHandler(ignoreCancelled=true) public void piston(BlockPistonExtendEvent e){if(e.getBlocks().stream().anyMatch(b->get(b)!=null))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void piston(BlockPistonRetractEvent e){if(e.getBlocks().stream().anyMatch(b->get(b)!=null))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void burn(BlockBurnEvent e){if(get(e.getBlock())!=null)e.setCancelled(true);}
    @EventHandler public void prepare(PrepareItemCraftEvent e){if(Arrays.stream(e.getInventory().getMatrix()).anyMatch(this::tagged))e.getInventory().setResult(null);}
    @EventHandler(ignoreCancelled=true) public void dispense(BlockDispenseEvent e){if(tagged(e.getItem()))e.setCancelled(true);}
    // Retire old minecarts safely: their owners can empty them and dismantle for a new barrel.
    @EventHandler(ignoreCancelled=true) public void legacyInteract(PlayerInteractEntityEvent e){if(!legacy(e.getRightClicked()))return;e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;StorageMinecart c=(StorageMinecart)e.getRightClicked();Player p=e.getPlayer();if(owns(p,c)&&p.hasPermission("autominer.use")){p.openInventory(c.getInventory());p.sendMessage("§eOld miner retired. Empty it, then use /autominer dismantle.");}}
    @EventHandler(ignoreCancelled=true) public void damage(VehicleDamageEvent e){if(legacy(e.getVehicle()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void destroy(VehicleDestroyEvent e){if(legacy(e.getVehicle()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void collide(VehicleEntityCollisionEvent e){if(legacy(e.getVehicle())||legacy(e.getEntity()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void portal(EntityPortalEvent e){if(legacy(e.getEntity()))e.setCancelled(true);}
    private void tick(){
        for(MinerMenu menu:new ArrayList<>(menus.values())){
            Player p=Bukkit.getPlayer(menu.player);
            if(p==null||!validMenu(p,menu)||p.getOpenInventory().getTopInventory()!=menu.inventory||get(menu.block)==null){
                menus.remove(menu.block,menu);
                if(p!=null&&p.getOpenInventory().getTopInventory()==menu.inventory)p.closeInventory();
            }
        }
        List<Barrel> activeMachines=new ArrayList<>();
        for(Block block:new ArrayList<>(machines)){
            if(!loaded(block.getWorld(),block.getX(),block.getZ())){machines.remove(block);waiting.remove(block);continue;}
            Barrel b=get(block);if(b==null){machines.remove(block);waiting.remove(block);continue;}if(active(b))activeMachines.add(b);
        }
        if(activeMachines.isEmpty())return;
        int count=Math.min(activeMachines.size(),Math.max(1,getConfig().getInt("max-active-carts-per-interval",16)));rotation=Math.floorMod(rotation,activeMachines.size());
        for(int i=0;i<count;i++){Barrel b=activeMachines.get((rotation+i)%activeMachines.size());try{step(b);}catch(Exception ex){String id=b.getPersistentDataContainer().get(owner,PersistentDataType.STRING);Player p=null;try{if(id!=null)p=Bukkit.getPlayer(UUID.fromString(id));}catch(IllegalArgumentException ignored){}stop(b,p,"Internal error: "+ex.getClass().getSimpleName()+" (see server console).");getLogger().log(java.util.logging.Level.WARNING,"Paused miner at "+b.getLocation(),ex);}}
        rotation=(rotation+count)%activeMachines.size();
    }
    private static boolean wet(Block b){return b.isLiquid()||b.getBlockData() instanceof Waterlogged w&&w.isWaterlogged()||b.getType()==Material.POWDER_SNOW;}
    private static boolean dangerousNeighbor(Block b){for(BlockFace f:List.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST,BlockFace.UP)){int x=b.getX()+f.getModX(),z=b.getZ()+f.getModZ();if(!loaded(b.getWorld(),x,z)||b.getY()+f.getModY()>=b.getWorld().getMaxHeight())return true;if(wet(b.getRelative(f)))return true;}return false;}
    private static boolean spawnProtected(Block b,Player p){
        if(p.isOp()||Bukkit.getSpawnRadius()<=0||Bukkit.getWorlds().isEmpty()||!b.getWorld().equals(Bukkit.getWorlds().get(0)))return false;
        Location spawn=b.getWorld().getSpawnLocation();return Math.max(Math.abs(b.getX()-spawn.getBlockX()),Math.abs(b.getZ()-spawn.getBlockZ()))<=Bukkit.getSpawnRadius();
    }
    private static ItemStack tool(Block b){Material m=b.getType();if(Tag.MINEABLE_PICKAXE.isTagged(m))return PICK;if(Tag.MINEABLE_SHOVEL.isTagged(m))return SHOVEL;if(Tag.MINEABLE_AXE.isTagged(m))return AXE;return null;}
    private record Cut(Block block,BlockData before,Collection<ItemStack> drops){}
    private static boolean take(ItemStack[] a,Material... types){for(int i=0;i<a.length;i++)if(a[i]!=null&&Arrays.asList(types).contains(a[i].getType())&&a[i].getAmount()>0){a[i].setAmount(a[i].getAmount()-1);if(a[i].getAmount()==0)a[i]=null;return true;}return false;}
    private static ItemStack[] copy(ItemStack[] items){return Arrays.stream(items).map(x->x==null?null:x.clone()).toArray(ItemStack[]::new);}
    private static boolean add(ItemStack[] a,ItemStack item){int left=item.getAmount();for(ItemStack existing:a)if(existing!=null&&existing.isSimilar(item)){int n=Math.min(left,Math.max(0,existing.getMaxStackSize()-existing.getAmount()));existing.setAmount(existing.getAmount()+n);left-=n;if(left==0)return true;}for(int i=0;i<a.length&&left>0;i++)if(a[i]==null||a[i].getType().isAir()){ItemStack x=item.clone();int n=Math.min(left,x.getMaxStackSize());x.setAmount(n);a[i]=x;left-=n;}return left==0;}

    private void step(Barrel old){
        Block base=old.getBlock();Barrel c=get(base);if(c==null||!active(c))return;
        PersistentDataContainer data=c.getPersistentDataContainer();String ownerId=data.get(owner,PersistentDataType.STRING);
        Player p=Bukkit.getPlayer(UUID.fromString(Objects.requireNonNull(ownerId)));World w=base.getWorld();Location a=base.getLocation().add(.5,.5,.5);
        if(p==null||p.getWorld()!=w||p.getLocation().distanceSquared(a)>Math.pow(Math.max(8,getConfig().getInt("owner-range",48)),2)){waitFor(base,p,"Owner must be online and within operating range.");return;}
        if(menus.containsKey(base)||!c.getInventory().getViewers().isEmpty()){waitFor(base,p,"Close the storage inventory.");return;}
        if(!p.hasPermission("autominer.use")||!enabled(w)||!solidFloor(base.getRelative(BlockFace.DOWN))){stop(c,p,"Mining disabled here or no solid floor.");return;}
        BlockFace d=BlockFace.valueOf(Objects.requireNonNull(data.get(facing,PersistentDataType.STRING)));
        if(!List.of(BlockFace.NORTH,BlockFace.SOUTH,BlockFace.EAST,BlockFace.WEST).contains(d)){stop(c,p,"Invalid direction.");return;}
        int nx=base.getX()+d.getModX(),ny=base.getY(),nz=base.getZ()+d.getModZ(),sx=d.getModZ(),sz=-d.getModX();
        if(ny<=w.getMinHeight()||ny+3>=w.getMaxHeight()){stop(c,p,"World boundary.");return;}
        for(int side=-1;side<=1;side++){
            int x=nx+side*sx,z=nz+side*sz;
            if(!loaded(w,x,z)||!loaded(w,x-1,z)||!loaded(w,x+1,z)||!loaded(w,x,z-1)||!loaded(w,x,z+1)){waitFor(base,p,"The next slice borders an unloaded chunk.");return;}
        }
        Block next=w.getBlockAt(nx,ny,nz),floor=next.getRelative(BlockFace.DOWN);
        if(!solidFloor(floor)){stop(c,p,"No solid floor ahead.");return;}
        waiting.remove(base);
        ItemStack[] initial=copy(c.getInventory().getStorageContents()),inventory=copy(initial);
        int remaining=data.getOrDefault(charge,PersistentDataType.INTEGER,0);
        if(remaining<=0){if(!take(inventory,Material.COAL,Material.CHARCOAL)){stop(c,p,"Out of coal or charcoal.");return;}remaining=Math.max(1,getConfig().getInt("slices-per-fuel",8));}
        List<Cut> cuts=new ArrayList<>();
        for(int side=-1;side<=1;side++)for(int dy=0;dy<3;dy++){
            Block b=w.getBlockAt(nx+side*sx,ny+dy,nz+side*sz);
            if(spawnProtected(b,p)||!w.getWorldBorder().isInside(b.getLocation().add(.5,.5,.5))||wet(b)||dangerousNeighbor(b)){stop(c,p,"Protected spawn, liquid or world edge ahead.");return;}
            if(b.getType().isAir())continue;
            ItemStack t=tool(b);if(t==null||b.getState() instanceof TileState||b.getType().hasGravity()||b.getType().getHardness()<0){stop(c,p,"Cannot safely mine "+b.getType()+".");return;}
            BlockData before=b.getBlockData().clone();
            BlockBreakEvent event=new BlockBreakEvent(b,p);event.setExpToDrop(0);Bukkit.getPluginManager().callEvent(event);
            if(event.isCancelled()||!event.isDropItems()||!b.getBlockData().equals(before)){stop(c,p,"Block mining denied or changed by another plugin.");return;}
            Collection<ItemStack> drops=b.getDrops(t);for(ItemStack drop:drops)if(!add(inventory,drop)){stop(c,p,"Storage full.");return;}
            cuts.add(new Cut(b,before,drops));
        }
        // Test permission for the destination block with a real BlockPlaceEvent.
        BlockState oldNext=next.getState();Directional newData=(Directional)Bukkit.createBlockData(Material.BARREL);newData.setFacing(d.getOppositeFace());
        boolean allowed=false;
        moving=true;
        try{
            next.setBlockData(newData,false);
            BlockPlaceEvent place=new BlockPlaceEvent(next,oldNext,floor,item(),p,true,EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(place);
            allowed=!place.isCancelled()&&place.canBuild()&&next.getType()==Material.BARREL;
        }finally{oldNext.update(true,false);moving=false;}
        if(!allowed){stop(c,p,"Machine movement denied by block protection.");return;}
        Barrel live=get(base);
        if(live==null||!active(live)||!owns(p,live)||menus.containsKey(base)||!live.getInventory().getViewers().isEmpty()||!Arrays.equals(initial,live.getInventory().getStorageContents())||cuts.stream().anyMatch(x->!x.block().getBlockData().equals(x.before()))||!next.getBlockData().equals(oldNext.getBlockData())){stop(c,p,"Inventory or blocks changed during preflight; retry.");return;}
        // All world mutations happen synchronously. Clear the source before
        // installing destination contents; a caught failure restores the source.
        BlockState sourceSnapshot=base.getState();
        try{
            for(Cut cut:cuts)cut.block().setType(Material.AIR,false);
            live.getInventory().clear();
            base.setType(Material.AIR,false);
            next.setBlockData(newData,false);
            Barrel target=(Barrel)next.getState();target.setCustomName("AutoMiner");
            PersistentDataContainer dest=target.getPersistentDataContainer();dest.set(marker,PersistentDataType.BYTE,(byte)1);dest.set(owner,PersistentDataType.STRING,ownerId);dest.set(facing,PersistentDataType.STRING,d.name());dest.set(running,PersistentDataType.BYTE,(byte)1);dest.set(charge,PersistentDataType.INTEGER,remaining-1);
            target.getSnapshotInventory().setStorageContents(inventory);
            if(!target.update(false,false))throw new IllegalStateException("Destination barrel update failed");
            // Re-read the actual live tile entity, rather than trusting the snapshot.
            Barrel placed=get(next);
            if(placed==null||!active(placed)||!owns(p,placed)||!d.name().equals(placed.getPersistentDataContainer().get(facing,PersistentDataType.STRING))||placed.getPersistentDataContainer().getOrDefault(charge,PersistentDataType.INTEGER,-1)!=remaining-1||!Arrays.equals(inventory,placed.getInventory().getStorageContents()))throw new IllegalStateException("Destination barrel did not retain its active state, fuel or inventory");
        }catch(Exception ex){
            if(next.getType()==Material.BARREL&&next.getState() instanceof Barrel b)b.getInventory().clear();
            next.setType(Material.AIR,false);
            for(Cut cut:cuts)cut.block().setBlockData(cut.before(),false);
            oldNext.update(true,false);sourceSnapshot.update(true,false);
            Barrel restored=get(base);if(restored!=null){restored.getInventory().setStorageContents(initial);setActive((Barrel)base.getState(),false);}
            throw ex;
        }
        machines.remove(base);waiting.remove(base);machines.add(next);
    }
    private Barrel nearest(Player p){return machines.stream().filter(b->b.getWorld().equals(p.getWorld())&&loaded(b.getWorld(),b.getX(),b.getZ())&&b.getLocation().add(.5,.5,.5).distanceSquared(p.getLocation())<=36).map(this::get).filter(Objects::nonNull).filter(b->owns(p,b)).min(Comparator.comparingDouble(b->b.getLocation().distanceSquared(p.getLocation()))).orElse(null);}
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("This command requires a player.");return true;}
        String action=args.length==0?"status":args[0].toLowerCase(Locale.ROOT);
        if(action.equals("give")){if(!p.hasPermission("autominer.admin")){p.sendMessage("§cNo permission.");return true;}if(!p.getInventory().addItem(item()).isEmpty())p.sendMessage("§eFree an inventory slot first.");else p.sendMessage("§aAutoMiner added.");return true;}
        if(!p.hasPermission("autominer.use")){p.sendMessage("§cNo permission.");return true;}
        if(action.equals("upgrade")){
            ItemStack held=p.getInventory().getItemInMainHand();
            if(held.getType()!=Material.CHEST_MINECART||!tagged(held)){p.sendMessage("§eHold an old AutoMiner item in your main hand.");return true;}
            if(held.getAmount()!=1){p.sendMessage("§eHold only one old miner at a time.");return true;}
            p.getInventory().setItemInMainHand(item());p.sendMessage("§aUpgraded to the barrel AutoMiner.");return true;
        }
        Barrel c=nearest(p);
        if(c==null){
            if(action.equals("dismantle")){
                StorageMinecart legacyCart=p.getNearbyEntities(6,6,6).stream().filter(this::legacy).map(e->(StorageMinecart)e).filter(e->owns(p,e)).findFirst().orElse(null);
                if(legacyCart!=null){if(!legacyCart.getInventory().isEmpty()||!legacyCart.getInventory().getViewers().isEmpty()||p.getInventory().firstEmpty()<0){p.sendMessage("§eEmpty and close the old miner and free an inventory slot.");return true;}legacyCart.remove();p.getInventory().addItem(item());p.sendMessage("§aConverted old miner to barrel.");return true;}
            }
            p.sendMessage("§eNo owned AutoMiner within six blocks.");return true;
        }
        switch(action){
            case "start"->{setActive(c,true);p.sendMessage("§aStarted.");}
            case "stop"->stop(c,p,"Paused.");
            case "status"->{
                String detail=active(c)?waiting.get(c.getBlock()):c.getPersistentDataContainer().get(reason,PersistentDataType.STRING);
                p.sendMessage("§6AutoMiner §7» "+(active(c)?detail==null?"§aRunning":"§eWaiting":"§ePaused")+" §7| Facing "+c.getPersistentDataContainer().get(facing,PersistentDataType.STRING)+" | Fuel slices: "+c.getPersistentDataContainer().getOrDefault(charge,PersistentDataType.INTEGER,0)+(detail==null?"":" | "+detail));
            }
            case "dismantle"->{if(active(c)||!c.getInventory().isEmpty()||menus.containsKey(c.getBlock())||!c.getInventory().getViewers().isEmpty()){p.sendMessage("§ePause, empty and close the machine before dismantling.");return true;}if(p.getInventory().firstEmpty()<0){p.sendMessage("§eFree an inventory slot first.");return true;}Block b=c.getBlock();if(spawnProtected(b,p)){p.sendMessage("§eProtected spawn.");return true;}b.setType(Material.AIR,false);machines.remove(b);p.getInventory().addItem(item());p.sendMessage("§aAutoMiner dismantled.");}
            default->{return false;}
        }
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command cmd,String alias,String[] args){if(args.length!=1)return List.of();List<String> options=new ArrayList<>(List.of("status","start","stop","dismantle","upgrade"));if(sender.hasPermission("autominer.admin"))options.add("give");return options.stream().filter(s->s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();}
}
