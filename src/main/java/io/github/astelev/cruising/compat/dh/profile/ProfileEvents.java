package io.github.astelev.cruising.compat.dh.profile;

@net.neoforged.fml.common.EventBusSubscriber(modid = "cruising")
public final class ProfileEvents {
  @net.neoforged.bus.api.SubscribeEvent
  public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
    GenerationDiagnostics.worldClosed();
  }

  @net.neoforged.bus.api.SubscribeEvent
  public static void commands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
    GenerationDiagnosticCommands.register(event.getDispatcher(), true);
  }

  @net.neoforged.bus.api.SubscribeEvent
  public static void started(net.neoforged.neoforge.event.server.ServerStartingEvent event) {
    GenerationDiagnostics.worldOpened();
  }

  private ProfileEvents() {}
}
