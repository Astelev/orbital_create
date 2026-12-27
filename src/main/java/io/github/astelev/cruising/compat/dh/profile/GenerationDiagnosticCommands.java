package io.github.astelev.cruising.compat.dh.profile;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class GenerationDiagnosticCommands {
  public static void register(CommandDispatcher<CommandSourceStack> dispatcher, boolean server) {
    if (!server) {
      dispatcher.register(Commands.literal("cruising_diagnostics").then(
          Commands.literal("watch")
              .then(Commands.argument("x", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                  .then(Commands.argument("z", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                      .executes(c -> watch(c.getSource(), IntegerArgumentType.getInteger(c, "x"),
                          IntegerArgumentType.getInteger(c, "z")))))));
    }
    dispatcher.register(
        Commands.literal(server ? "cruising_diagnostics_server" : "cruising_diagnostics")
            .requires(s -> !server || s.hasPermission(2))
            .then(
                Commands.literal("start")
                    .executes(c -> start(c.getSource(), 120))
                    .then(
                        Commands.argument("seconds", IntegerArgumentType.integer(10, 300))
                            .executes(
                                c ->
                                    start(
                                        c.getSource(),
                                        IntegerArgumentType.getInteger(c, "seconds")))))
            .then(
                Commands.literal("stop")
                    .executes(
                        c -> {
                          GenerationDiagnostics.stop();
                          c.getSource()
                              .sendSuccess(
                                  () ->
                                      Component.literal(
                                          "Cruising: finishing diagnostic capture; output paths"
                                              + " will appear in latest.log."),
                                  false);
                          return 1;
                        }))
            .then(
                Commands.literal("report")
                    .executes(
                        c -> {
                          GenerationDiagnostics.report();
                          c.getSource()
                              .sendSuccess(
                                  () ->
                                      Component.literal(
                                          "Cruising: generation snapshot requested; see"
                                              + " latest.log."),
                                  false);
                          return 1;
                        })));
  }

  private static int watch(CommandSourceStack source, int x, int z) {
    GenerationDiagnostics.startWatching(x, z);
    source.sendSuccess(() -> Component.literal("Cruising: requested a new 60s DH watch at "
        + x + ", " + z + ". Output filename will include -watch-x" + x + "-z" + z + "."), false);
    return 1;
  }

  private static int start(CommandSourceStack source, int seconds) {
    GenerationDiagnostics.start(seconds);
    source.sendSuccess(
        () ->
            Component.literal(
                "Cruising: requested "
                    + seconds
                    + "s generation capture. Fly into new terrain; files will be in"
                    + " logs/cruising-diagnostics."),
        false);
    return 1;
  }

  private GenerationDiagnosticCommands() {}
}
