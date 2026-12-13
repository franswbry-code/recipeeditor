package com.example.recipeeditor;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.Item;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

@Mod.EventBusSubscriber(modid = RecipeEditorMod.MODID)
public class Comandos {

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher(), event.getBuildContext());
    }

    private static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext ctx) {
        d.register(Commands.literal("receita")
            .requires(s -> s.hasPermission(2))
            .then(Commands.literal("editar")
                .executes(c -> abrir(c, false))
                .then(Commands.literal("semforma").executes(c -> abrir(c, true))))
            .then(Commands.literal("remover")
                .then(Commands.argument("item", ItemArgument.item(ctx)).executes(Comandos::remover)))
            .then(Commands.literal("restaurar")
                .then(Commands.argument("item", ItemArgument.item(ctx)).executes(Comandos::restaurar))));
    }

    private static int abrir(CommandContext<CommandSourceStack> c, boolean semForma) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        p.openMenu(new SimpleMenuProvider(
            (id, inv, pl) -> new EditorMenu(id, inv, semForma),
            Component.literal(semForma ? "Receita sem forma" : "Receita com forma")));
        return 1;
    }

    private static int remover(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Item item = ItemArgument.getItem(c, "item").getItem();
        try {
            final int n = RecipeEditor.remover(src.getServer(), item);
            src.sendSuccess(() -> Component.literal(n + " receita(s) desativada(s)."), true);
            return n;
        } catch (IOException e) {
            src.sendFailure(Component.literal("Erro: " + e.getMessage()));
            return 0;
        }
    }

    private static int restaurar(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Item item = ItemArgument.getItem(c, "item").getItem();
        try {
            RecipeEditor.restaurar(src.getServer(), item);
            src.sendSuccess(() -> Component.literal("Receitas originais restauradas."), true);
            return 1;
        } catch (IOException e) {
            src.sendFailure(Component.literal("Erro: " + e.getMessage()));
            return 0;
        }
    }
}
