package io.github.astelev.cruising.gametest;

import com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper_neoforge;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.api.enums.worldGeneration.*;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.level.IDhServerLevel;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.DhFlightState;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import io.github.astelev.cruising.compat.dh.profile.GenerationDiagnosticCommands;
import io.github.astelev.cruising.compat.dh.profile.GenerationDiagnostics;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import java.util.concurrent.*;

/** Runs on real transformed DH 3.5 classes; timings compare equal final detail, not unequal footprints. */
@net.neoforged.fml.common.EventBusSubscriber(modid="cruising",value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class Dh350ClientSmoke {
 private static int ticks,phase; private static long frames; private static boolean positioning;
 @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) throws Exception {
  if(!Boolean.getBoolean("cruising.dh350Smoke"))return;
  var mc=Minecraft.getInstance();mc.options.pauseOnLostFocus=false;
  if(mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen)
   for(var w:mc.screen.children())if(w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().contains("I know")){b.onPress();return;}
  if(++ticks>3000)throw new AssertionError("DH350 timeout phase="+phase);
  if(mc.level==null||mc.player==null||mc.getSingleplayerServer()==null)return;
  if(!positioning){positioning=true;mc.getSingleplayerServer().execute(()->{
   var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayers().getFirst();
   player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);player.setHealth(20);player.getAbilities().flying=true;player.onUpdateAbilities();
   player.teleportTo(server.overworld(),0,202,0,0,55);player.setNoGravity(true);server.overworld().setDayTime(6000);
  });return;}
  if(phase==2 && !DhFlightState.bypassMotionPause()){
   phase=3;
   var server=mc.getSingleplayerServer();
   server.execute(()->server.getPlayerList().getPlayers().getFirst().teleportTo(server.overworld(),96,202,0,0,55));
   return;
  }
  if(phase==3 && mc.player.getX()>80 && DhFlightState.minimumDetail()>0){
   CruisingSpeed.LOGGER.info("DH350_FLIGHT_CAMERA entering at Y={}, detail={}",mc.player.getY(),DhFlightState.minimumDetail());
   phase=4;return;
  }
  if(phase==4 && !DhFlightState.bypassMotionPause()){
   CruisingSpeed.LOGGER.info("DH350_FLIGHT_CAMERA PASS low altitude movement and quiet recovery");
   mc.stop();phase=5;return;
  }
  if(ticks<100||Math.abs(mc.player.getX())>16||Math.abs(mc.player.getZ())>16)return;
  if(phase==0){
   if(ProgressiveConfig.enabled())throw new AssertionError("Legacy staging enabled by default on DH350");
   var world=SharedApi.getAbstractDhWorld().getLevel(ServerLevelWrapper_neoforge.getWrapper(mc.getSingleplayerServer().overworld()));
   if(!(world instanceof com.seibel.distanthorizons.core.level.DhClientServerLevel combined)
       || combined.clientside.ClientRenderStateRef.get()==null) return;
   if(Boolean.getBoolean("cruising.flightCoverageSmoke")){
    FlightCoverageSmoke.run(combined);
    if (GenerationDiagnostics.forced()) {
     var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
     GenerationDiagnosticCommands.register(dispatcher, false);
     GenerationDiagnostics.stop();
     dispatcher.execute("cruising_diagnostics watch -32 -96", mc.getSingleplayerServer().createCommandSourceStack());
    }
    phase=2;return;
   }
   // Transform and exercise queue/provider mixins after the real render tree exists.
   if(!Boolean.getBoolean("cruising.dh350RenderOnly"))DhProgressiveSmoke.run(mc);
   ProgressiveConfig.LEGACY.set(false);
   if(!Boolean.getBoolean("cruising.dh350RenderOnly"))FlightCoverageSmoke.run(combined);
   var method=DhClientSmoke.class.getDeclaredMethod("verifyGenerationPriority",Object.class);method.setAccessible(true);
   var definition=com.seibel.distanthorizons.coreapi.DependencyInjection.OverrideInjector.INSTANCE.get(com.seibel.distanthorizons.api.interfaces.render.renderDef.AbstractDhApiRenderDefinition.class);
   var format=definition.getTerrainVertexFormat();
   if(format!=com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat.INDEXED_POS_TEXTURE_SIZE_COLORS_OFFSET_BLOCK_MATERIAL_META)throw new AssertionError("DH350 compact vertex format lost: "+format);
   CruisingSpeed.LOGGER.info("DH350_VERTEX_FORMAT {}",format);
   method.invoke(null,combined.clientside.ClientRenderStateRef.get().quadtree);
   verifyNativeMeshGroups(combined.clientside.ClientRenderStateRef.get().quadtree,combined);
   if(!Boolean.getBoolean("cruising.dh350RenderOnly"))benchmark((IDhServerLevel)world);
   frames=io.github.astelev.cruising.client.FallbackPlaneRenderer.drawnFrames();
   io.github.astelev.cruising.compat.dh.DhFlightConfig.FALLBACK_HEIGHT.set(-128);
   mc.options.hideGui=true;
   phase=1;return;
  }
  if(phase==1 && io.github.astelev.cruising.client.FallbackPlaneRenderer.drawnFrames()>frames+3){
   if(io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig.enabled())throw new AssertionError("Legacy state leaked after benchmark");
   var world=(com.seibel.distanthorizons.core.level.DhClientServerLevel)SharedApi.getAbstractDhWorld().getLevel(ServerLevelWrapper_neoforge.getWrapper(mc.getSingleplayerServer().overworld()));
   var ready=new java.util.ArrayList<com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection>();
   world.clientside.ClientRenderStateRef.get().quadtree.populateListWithEnabledRenderSections(ready);
   long uploaded=ready.stream().filter(r->r.renderBufferContainer!=null&&r.renderBufferContainer.buffersUploaded&&r.renderBufferContainer.vboBufferCount()>0).count();
   if(uploaded==0)return;
   if(net.neoforged.fml.ModList.get().isLoaded("around_planet")){
    long curves=Class.forName("io.github.astelev.around_planet.client.SurfaceRenderState").getField("dhDraws").getLong(null);
    if(curves==0)throw new AssertionError("Planet curvature uniform was not used");
   }
   CruisingSpeed.LOGGER.info("DH350_RENDER_BUFFERS uploaded={} canonicalPosition={}",uploaded,mc.player.position());
   net.minecraft.client.Screenshot.grab(mc.gameDirectory,"dh350-render.png",mc.getMainRenderTarget(),m->{});
   CruisingSpeed.LOGGER.info("DH350_CLIENT_PASS native default; legacy explicit opt-in; zoom/reload/root mesh priorities preserved; actual surface benchmark; native GPU rendering");
   mc.stop();phase=5;
  }
 }
 private static void verifyNativeMeshGroups(com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree tree,com.seibel.distanthorizons.core.level.IDhClientLevel level)throws Exception{
  var cls=com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection.class;
  var compare=tree.getClass().getDeclaredMethod("lambda$loadQueuedSections$0",boolean.class,com.seibel.distanthorizons.core.render.CameraZoom.class,com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D.class,cls,cls);compare.setAccessible(true);
  long ahead=DhSectionPos.encode((byte)8,20,0),behind=DhSectionPos.encode((byte)8,-21,0);
  var reload=new com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection(ahead,tree,level,null){@Override public boolean canRender(){return true;}};
  var hole=new com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection(behind,tree,level,null){@Override public boolean canRender(){return false;}};
  var target=new com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D(0,0);
  io.github.astelev.cruising.compat.dh.DhFlightState.publish(true,0);io.github.astelev.cruising.compat.dh.DhFlightState.travelVelocity(100,0);
  io.github.astelev.cruising.compat.dh.DhGenerationPriority.beginSort();
  try {if((Integer)compare.invoke(tree,false,com.seibel.distanthorizons.core.render.CameraZoom.INSTANCE,target,reload,hole)<=0)throw new AssertionError("Forward reload overtook missing terrain");}
  finally{io.github.astelev.cruising.compat.dh.DhGenerationPriority.endSort();io.github.astelev.cruising.compat.dh.DhFlightState.publish(false,0);reload.close();hole.close();}
 }
 private static void benchmark(IDhServerLevel level)throws Exception{
  var saved=Config.Common.WorldGenerator.generatorPlan.get();Config.Common.WorldGenerator.generatorPlan.set(EDhApiGeneratorPlan.SURFACE_ONLY);
  var generator=new DhWorldGenerator(level);var executor=Executors.newSingleThreadExecutor();
  try {
   // Warm-up once, then alternate order on two independent, non-overlapping patches.
   generate(generator,executor,3,32,64);
   for(int round=0;round<2;round++)for(int order=0;order<2;order++){
    boolean staged=(order==0)==(round==0);int x=80+round*64,z=128;long started=System.nanoTime();double first=0;
    if(staged){first=generate(generator,executor,3,x,z);generate(generator,executor,2,x,z);generate(generator,executor,1,x,z);}
    double fine=generate(generator,executor,0,x,z);
    CruisingSpeed.LOGGER.info("DH350_SURFACE_BENCH round={} staged={} sameFinalDetail=0 firstSurfaceMs={} finalGenerationMs={} totalWallMs={}",round,staged,staged?first:fine,fine,(System.nanoTime()-started)/1e6);
   }
  }finally{executor.shutdownNow();Config.Common.WorldGenerator.generatorPlan.set(saved);}
 }
 private static double generate(DhWorldGenerator generator,ExecutorService executor,int detail,int x,int z)throws Exception{
  long pos=DhSectionPos.convertToDetailLevel(DhSectionPos.encode((byte)6,x,z),(byte)(6+detail));long start=System.nanoTime();
  try(var source=FullDataSourceV2.createEmpty(pos)){
   source.setRunApiSetterValidation(generator.runApiValidation());
   generator.generateLod(DhSectionPos.getMinCornerBlockX(pos)/16,DhSectionPos.getMinCornerBlockZ(pos)/16,DhSectionPos.getX(pos),DhSectionPos.getZ(pos),(byte)detail,source,EDhApiDistantGeneratorMode.FEATURES,executor,r->{}).get(90,TimeUnit.SECONDS);
   int count=0;for(int a=0;a<64;a++)for(int b=0;b<64;b++){var column=source.tryGetColumnAtRelPos(a,b);if(column!=null&&!column.isEmpty())count++;}
   if(count!=4096)throw new AssertionError("DH350 surface incomplete: "+count);
  }return(System.nanoTime()-start)/1e6;
 }
}
