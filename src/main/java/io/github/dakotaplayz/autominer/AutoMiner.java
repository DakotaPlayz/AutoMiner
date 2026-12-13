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
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class AutoMiner extends JavaPlugin implements Listener, TabCompleter {
    private NamespacedKey marker, owner, facing, running, charge, recipe, anchorX, anchorY, anchorZ;
    private static final ItemStack PICK = new ItemStack(Material.DIAMOND_PICKAXE);
    private static final ItemStack SHOVEL = new ItemStack(Material.DIAMOND_SHOVEL);
    private static final ItemStack AXE = new ItemStack(Material.DIAMOND_AXE);
    private int rotation;

    @Override public void onEnable() {
        saveDefaultConfig();
        marker=key("miner"); owner=key("owner"); facing=key("facing"); running=key("running"); charge=key("charge"); recipe=key("recipe");
        anchorX=key("x"); anchorY=key("y"); anchorZ=key("z");
        Bukkit.getPluginManager().registerEvents(this,this);
        Objects.requireNonNull(getCommand("autominer")).setTabCompleter(this);
        ShapedRecipe craft=new ShapedRecipe(recipe, item());
        craft.shape(" P ","CFC"," R ");
        craft.setIngredient('P',Material.DIAMOND_PICKAXE);
        craft.setIngredient('C',Material.IRON_BLOCK);
        craft.setIngredient('F',Material.FURNACE_MINECART);
        craft.setIngredient('R',Material.CHEST);
        Bukkit.removeRecipe(recipe); Bukkit.addRecipe(craft);
        Bukkit.getScheduler().runTaskTimer(this,this::tick,20L,Math.max(10,getConfig().getInt("interval-ticks",40)));
    }
    @Override public void onDisable() { Bukkit.removeRecipe(recipe); }
    private NamespacedKey key(String name){return new NamespacedKey(this,name);}
    @SuppressWarnings("deprecation") private ItemStack item(){
        ItemStack stack=new ItemStack(Material.CHEST_MINECART);
        ItemMeta meta=stack.getItemMeta(); meta.setDisplayName("§6AutoMiner");
        meta.setLore(List.of("§7Place on a straight rail while facing the tunnel.","§7Right click: storage | Sneak + right click: start/stop", "§7Load coal/charcoal and ordinary rails."));
        meta.getPersistentDataContainer().set(marker,PersistentDataType.BYTE,(byte)1);stack.setItemMeta(meta);return stack;
    }
    private boolean tagged(ItemStack item){return item!=null&&item.hasItemMeta()&&item.getItemMeta().getPersistentDataContainer().has(marker,PersistentDataType.BYTE);}
    private boolean miner(Entity entity){return entity instanceof StorageMinecart&&entity.getPersistentDataContainer().has(marker,PersistentDataType.BYTE);}
    private boolean active(StorageMinecart cart){return cart.getPersistentDataContainer().getOrDefault(running,PersistentDataType.BYTE,(byte)0)==1;}
    private boolean owns(Player p,StorageMinecart c){return p.getUniqueId().toString().equals(c.getPersistentDataContainer().get(owner,PersistentDataType.STRING));}
    private void setActive(StorageMinecart c,boolean value){c.getPersistentDataContainer().set(running,PersistentDataType.BYTE,(byte)(value?1:0));}
    private void stop(StorageMinecart c,Player p,String reason){setActive(c,false);if(p!=null)p.sendMessage("§6AutoMiner §7» §e"+reason);}
    private static BlockFace cardinal(Player p){Vector v=p.getLocation().getDirection();return Math.abs(v.getX())>Math.abs(v.getZ())?(v.getX()>0?BlockFace.EAST:BlockFace.WEST):(v.getZ()>0?BlockFace.SOUTH:BlockFace.NORTH);}
    private static Rail.Shape shape(BlockFace d){return d==BlockFace.EAST||d==BlockFace.WEST?Rail.Shape.EAST_WEST:Rail.Shape.NORTH_SOUTH;}
    private static boolean straight(Block b,BlockFace d){return b.getBlockData() instanceof Rail r && r.getShape()==shape(d) && !wet(b);}
    private Location anchor(StorageMinecart c){PersistentDataContainer p=c.getPersistentDataContainer();Location l=c.getLocation();return new Location(c.getWorld(),p.getOrDefault(anchorX,PersistentDataType.INTEGER,l.getBlockX())+.5,p.getOrDefault(anchorY,PersistentDataType.INTEGER,l.getBlockY())+.1,p.getOrDefault(anchorZ,PersistentDataType.INTEGER,l.getBlockZ())+.5);}
    private void anchor(StorageMinecart c,Block b){PersistentDataContainer p=c.getPersistentDataContainer();p.set(anchorX,PersistentDataType.INTEGER,b.getX());p.set(anchorY,PersistentDataType.INTEGER,b.getY());p.set(anchorZ,PersistentDataType.INTEGER,b.getZ());}
    private static boolean loaded(World w,int x,int z){return w.isChunkLoaded(x>>4,z>>4);}
    private boolean enabled(World w){return !getConfig().getStringList("disabled-worlds").contains(w.getName());}

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void place(PlayerInteractEvent e){
        if(e.getAction()!=Action.RIGHT_CLICK_BLOCK||!tagged(e.getItem())||e.getHand()==null)return;
        boolean denied=e.useInteractedBlock()==Event.Result.DENY||e.useItemInHand()==Event.Result.DENY;
        e.setCancelled(true); if(denied)return;
        Player p=e.getPlayer();Block b=e.getClickedBlock();BlockFace d=cardinal(p);
        if(!p.hasPermission("autominer.use")||b==null||!enabled(p.getWorld())||!straight(b,d)){p.sendMessage("§ePlace AutoMiner on a dry straight rail facing along the rail.");return;}
        if(!b.getWorld().getNearbyEntities(b.getLocation().add(.5,.1,.5),.6,.8,.6,x->x instanceof Minecart).isEmpty()){p.sendMessage("§eThat rail is occupied.");return;}
        StorageMinecart c=b.getWorld().spawn(b.getLocation().add(.5,.1,.5),StorageMinecart.class);
        PersistentDataContainer data=c.getPersistentDataContainer();data.set(marker,PersistentDataType.BYTE,(byte)1);data.set(owner,PersistentDataType.STRING,p.getUniqueId().toString());data.set(facing,PersistentDataType.STRING,d.name());data.set(charge,PersistentDataType.INTEGER,0);anchor(c,b);setActive(c,false);
        c.setMaxSpeed(0);c.setVelocity(new Vector());c.setCustomName("AutoMiner");c.setCustomNameVisible(true);c.setPersistent(true);
        EntityPlaceEvent check=new EntityPlaceEvent(c,p,b,e.getBlockFace(),e.getHand());Bukkit.getPluginManager().callEvent(check);
        if(check.isCancelled()||!c.isValid()){c.remove();return;}
        if(p.getGameMode()!=GameMode.CREATIVE){ItemStack held=e.getHand()==EquipmentSlot.HAND?p.getInventory().getItemInMainHand():p.getInventory().getItemInOffHand();if(!tagged(held)){c.remove();return;}held.setAmount(held.getAmount()-1);if(e.getHand()==EquipmentSlot.HAND)p.getInventory().setItemInMainHand(held);else p.getInventory().setItemInOffHand(held);}
        p.sendMessage("§6AutoMiner placed facing "+d+". §7Load fuel and rails, then sneak-right-click to start.");
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){
        if(!miner(e.getRightClicked()))return;StorageMinecart c=(StorageMinecart)e.getRightClicked();Player p=e.getPlayer();e.setCancelled(true);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        if(!owns(p,c)||!p.hasPermission("autominer.use")){p.sendMessage("§cThis AutoMiner belongs to another player.");return;}
        if(p.isSneaking()){if(active(c))stop(c,p,"Paused.");else{setActive(c,true);p.sendMessage("§aAutoMiner started.");}}
        else {setActive(c,false);p.openInventory(c.getInventory());}
    }
    @EventHandler(ignoreCancelled=true) public void open(InventoryOpenEvent e){if(e.getInventory().getHolder() instanceof StorageMinecart c&&miner(c)){if(!(e.getPlayer() instanceof Player p)||!owns(p,c)||!p.hasPermission("autominer.use"))e.setCancelled(true);else setActive(c,false);}}
    @EventHandler(ignoreCancelled=true) public void hopper(InventoryMoveItemEvent e){if((e.getSource().getHolder() instanceof Entity x&&miner(x))||(e.getDestination().getHolder() instanceof Entity y&&miner(y)))e.setCancelled(true);}
    @EventHandler public void prepare(PrepareItemCraftEvent e){if(Arrays.stream(e.getInventory().getMatrix()).anyMatch(this::tagged))e.getInventory().setResult(null);}
    @EventHandler(ignoreCancelled=true) public void dispense(BlockDispenseEvent e){if(tagged(e.getItem()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void damage(VehicleDamageEvent e){if(miner(e.getVehicle()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void destroy(VehicleDestroyEvent e){if(miner(e.getVehicle()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void collide(VehicleEntityCollisionEvent e){if(miner(e.getVehicle())||miner(e.getEntity())){e.setCancelled(true);e.setCollisionCancelled(true);e.setPickupCancelled(true);}}
    @EventHandler(ignoreCancelled=true) public void portal(EntityPortalEvent e){if(miner(e.getEntity()))e.setCancelled(true);}

    private void tick(){
        List<StorageMinecart> carts=new ArrayList<>();
        for(World w:Bukkit.getWorlds())for(StorageMinecart c:w.getEntitiesByClass(StorageMinecart.class))if(miner(c)){c.setMaxSpeed(0);c.setVelocity(new Vector());if(active(c))carts.add(c);}
        carts.sort(Comparator.comparing(Entity::getUniqueId));if(carts.isEmpty())return;
        int count=Math.min(carts.size(),Math.max(1,getConfig().getInt("max-active-carts-per-interval",16)));rotation=Math.floorMod(rotation,carts.size());
        for(int i=0;i<count;i++){StorageMinecart c=carts.get((rotation+i)%carts.size());try{step(c);}catch(Exception ex){stop(c,null,"Error");getLogger().warning("Paused miner "+c.getUniqueId()+": "+ex);}}rotation=(rotation+count)%carts.size();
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
    private void step(StorageMinecart c){
        if(!c.isValid()||!active(c)||!c.getInventory().getViewers().isEmpty())return;
        PersistentDataContainer data=c.getPersistentDataContainer();Player p=Bukkit.getPlayer(UUID.fromString(Objects.requireNonNull(data.get(owner,PersistentDataType.STRING))));World w=c.getWorld();Location a=anchor(c);
        if(p==null||p.getWorld()!=w||p.getLocation().distanceSquared(a)>Math.pow(Math.max(8,getConfig().getInt("owner-range",48)),2))return;
        if(!p.hasPermission("autominer.use")||!enabled(w)){stop(c,p,"Mining is disabled here.");return;}
        if(!loaded(w,a.getBlockX(),a.getBlockZ()))return;
        BlockFace d=BlockFace.valueOf(Objects.requireNonNull(data.get(facing,PersistentDataType.STRING)));Block base=a.getBlock();
        if(!straight(base,d)){stop(c,p,"Current rail is missing or not straight.");return;}
        if(c.getLocation().distanceSquared(a)>0.75){stop(c,p,"Cart was moved; dismantle and place it again.");return;}
        c.setVelocity(new Vector());c.setMaxSpeed(0);
        int nx=base.getX()+d.getModX(),ny=base.getY(),nz=base.getZ()+d.getModZ();
        if(ny<=w.getMinHeight()||ny+3>=w.getMaxHeight()||!w.getWorldBorder().isInside(new Location(w,nx+.5,ny,nz+.5))){stop(c,p,"World boundary.");return;}
        int sx=d.getModZ(),sz=-d.getModX();
        for(int side=-1;side<=1;side++)if(!loaded(w,nx+side*sx,nz+side*sz)){return;}
        for(int ix=nx-2;ix<=nx+2;ix++)for(int iz=nz-2;iz<=nz+2;iz++)if(!loaded(w,ix,iz))return;
        Block next=w.getBlockAt(nx,ny,nz),floor=next.getRelative(BlockFace.DOWN);
        if(!floor.getType().isSolid()||wet(floor)){stop(c,p,"No solid floor for the next rail.");return;}
        if(!w.getNearbyEntities(next.getLocation().add(.5,1.0,.5),1.4,1.5,1.4,x->x instanceof LivingEntity||x instanceof Minecart).stream().filter(x->!x.getUniqueId().equals(c.getUniqueId())).toList().isEmpty()){stop(c,p,"Entity in the excavation area.");return;}
        boolean existingRail=straight(next,d);ItemStack[] initial=copy(c.getInventory().getStorageContents());ItemStack[] inventory=copy(initial);
        int remaining=data.getOrDefault(charge,PersistentDataType.INTEGER,0);
        if(remaining<=0){if(!take(inventory,Material.COAL,Material.CHARCOAL)){stop(c,p,"Out of coal or charcoal.");return;}remaining=Math.max(1,getConfig().getInt("slices-per-fuel",8));}
        if(!existingRail&&!take(inventory,Material.RAIL)){stop(c,p,"Out of ordinary rails.");return;}
        List<Cut> cuts=new ArrayList<>();
        for(int side=-1;side<=1;side++)for(int dy=0;dy<3;dy++){
            Block b=w.getBlockAt(nx+side*sx,ny+dy,nz+side*sz);
            if(spawnProtected(b,p)||!w.getWorldBorder().isInside(b.getLocation().add(.5,.5,.5))||wet(b)||dangerousNeighbor(b)){stop(c,p,"Protected spawn, liquid, world edge or unloaded neighboring chunk ahead.");return;}
            if(b.getType().isAir()||(b.equals(next)&&existingRail))continue;
            ItemStack t=tool(b);if(t==null||b.getState() instanceof TileState||b.getType().hasGravity()||b.getType().getHardness()<0){stop(c,p,"Cannot safely mine "+b.getType()+".");return;}
            BlockBreakEvent event=new BlockBreakEvent(b,p);event.setExpToDrop(0);Bukkit.getPluginManager().callEvent(event);
            if(event.isCancelled()||!event.isDropItems()){stop(c,p,"Block mining denied by a protection or drop-control plugin.");return;}
            Collection<ItemStack> drops=b.getDrops(t);for(ItemStack drop:drops)if(!add(inventory,drop)){stop(c,p,"Storage full.");return;}
            cuts.add(new Cut(b,b.getBlockData().clone(),drops));
        }
        if(!Arrays.equals(initial,c.getInventory().getStorageContents())||cuts.stream().anyMatch(x->!x.block().getBlockData().equals(x.before()))||!active(c)||!c.isValid()) {stop(c,p,"Inventory or blocks changed during preflight; retry.");return;}
        BlockState oldNext=next.getState();Rail rail=null;
        if(!existingRail){rail=(Rail)Bukkit.createBlockData(Material.RAIL);rail.setShape(shape(d));if(!rail.isSupported(next)){stop(c,p,"Rail cannot be supported here.");return;}
            next.setBlockData(rail,false);boolean allowed;
            try{BlockPlaceEvent place=new BlockPlaceEvent(next,oldNext,floor,new ItemStack(Material.RAIL),p,true,EquipmentSlot.HAND);Bukkit.getPluginManager().callEvent(place);allowed=!place.isCancelled()&&place.canBuild()&&next.getType()==Material.RAIL;}
            finally{oldNext.update(true,false);}
            if(!allowed){stop(c,p,"Rail placement denied.");return;}
        }
        if(!c.isValid()||!active(c)||!Arrays.equals(initial,c.getInventory().getStorageContents())||cuts.stream().anyMatch(x->!x.block().getBlockData().equals(x.before()))){stop(c,p,"Preflight changed; retry.");return;}
        for(Cut cut:cuts)cut.block().setType(Material.AIR,false);
        if(!existingRail)next.setBlockData(rail,false);
        c.getInventory().setStorageContents(inventory);data.set(charge,PersistentDataType.INTEGER,remaining-1);
        Location dest=next.getLocation().add(.5,.1,.5);dest.setYaw(switch(d){case SOUTH->0;case WEST->90;case NORTH->180;default->-90;});
        if(c.teleport(dest)){anchor(c,next);c.setVelocity(new Vector());}else stop(c,p,"Tunnel mined but cart movement was denied; restart to retry.");
    }
    private StorageMinecart nearest(Player p){return p.getNearbyEntities(6,6,6).stream().filter(this::miner).map(x->(StorageMinecart)x).filter(c->owns(p,c)).min(Comparator.comparingDouble(c->c.getLocation().distanceSquared(p.getLocation()))).orElse(null);}
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("This command requires a player.");return true;}
        String action=args.length==0?"status":args[0].toLowerCase(Locale.ROOT);
        if(action.equals("give")){if(!p.hasPermission("autominer.admin")){p.sendMessage("§cNo permission.");return true;}if(!p.getInventory().addItem(item()).isEmpty())p.sendMessage("§eFree an inventory slot first.");else p.sendMessage("§aAutoMiner added.");return true;}
        if(!p.hasPermission("autominer.use")){p.sendMessage("§cNo permission.");return true;}StorageMinecart c=nearest(p);if(c==null){p.sendMessage("§eNo owned AutoMiner within six blocks.");return true;}
        switch(action){case "start"->{setActive(c,true);p.sendMessage("§aStarted.");}case "stop"->stop(c,p,"Paused.");case "status"->p.sendMessage("§6AutoMiner §7» "+(active(c)?"§aRunning":"§ePaused")+" §7| Facing "+c.getPersistentDataContainer().get(facing,PersistentDataType.STRING)+" | Fuel slices: "+c.getPersistentDataContainer().getOrDefault(charge,PersistentDataType.INTEGER,0));case "dismantle"->{if(active(c)||!c.getInventory().isEmpty()||!c.getInventory().getViewers().isEmpty()){p.sendMessage("§ePause, empty and close the cart before dismantling.");return true;}if(p.getInventory().firstEmpty()<0){p.sendMessage("§eFree an inventory slot first.");return true;}c.remove();p.getInventory().addItem(item());p.sendMessage("§aAutoMiner dismantled.");}default->{return false;}}return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command cmd,String alias,String[] args){if(args.length!=1)return List.of();List<String> options=new ArrayList<>(List.of("status","start","stop","dismantle"));if(sender.hasPermission("autominer.admin"))options.add("give");return options.stream().filter(s->s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();}
}
