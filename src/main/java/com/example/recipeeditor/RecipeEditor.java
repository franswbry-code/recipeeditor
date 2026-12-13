package com.example.recipeeditor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Escreve um datapack dentro do mundo (pasta datapacks/recipeeditor):
 *  - receitas originais são desativadas com a condição "forge:false";
 *  - a receita nova entra como recipeeditor:<item>.
 * Depois recarrega os recursos do servidor.
 */
public final class RecipeEditor {
    private static final String PACK = "recipeeditor";
    private static final String MARK = "recipeeditor_for";
    private static final String KIND = "recipeeditor_kind";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private RecipeEditor() {}

    // ---------- API pública ----------

    /** Cria/substitui a receita de crafting do item. Retorna quantas originais foram desativadas. */
    public static int editar(MinecraftServer server, Item target, int count, ItemStack[] grid, boolean shapeless) throws IOException {
        JsonObject recipe = shapeless ? buildShapeless(target, count, grid) : buildShaped(target, count, grid);

        Path root = packRoot(server);
        ensurePack(root);
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(target);

        deleteMarked(root, id.toString(), "custom"); // remove a receita nova anterior deste item
        int disabled = disableOriginals(server, root, target, false);

        recipe.addProperty(MARK, id.toString());
        recipe.addProperty(KIND, "custom");
        Path f = root.resolve("data").resolve(PACK).resolve("recipes")
            .resolve(id.getNamespace() + "_" + id.getPath().replace('/', '_') + ".json");
        Files.createDirectories(f.getParent());
        Files.writeString(f, GSON.toJson(recipe));

        recarregar(server);
        return disabled;
    }

    /** Desativa TODAS as receitas (qualquer tipo) que produzem o item. */
    public static int remover(MinecraftServer server, Item target) throws IOException {
        Path root = packRoot(server);
        ensurePack(root);
        int n = disableOriginals(server, root, target, true);
        recarregar(server);
        return n;
    }

    /** Apaga tudo que este mod criou para o item e volta às receitas originais. */
    public static void restaurar(MinecraftServer server, Item target) throws IOException {
        Path root = packRoot(server);
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(target);
        deleteMarked(root, id.toString(), null);
        recarregar(server);
    }

    // ---------- construção das receitas ----------

    private static JsonObject buildShaped(Item target, int count, ItemStack[] grid) {
        int minR = 3, maxR = -1, minC = 3, maxC = -1;
        for (int i = 0; i < 9; i++) {
            if (grid[i].isEmpty()) continue;
            int r = i / 3, c = i % 3;
            minR = Math.min(minR, r); maxR = Math.max(maxR, r);
            minC = Math.min(minC, c); maxC = Math.max(maxC, c);
        }
        if (maxR < 0) throw new IllegalStateException("a grade está vazia.");

        Map<Item, Character> keys = new LinkedHashMap<>();
        char next = 'A';
        JsonArray pattern = new JsonArray();
        for (int r = minR; r <= maxR; r++) {
            StringBuilder sb = new StringBuilder();
            for (int c = minC; c <= maxC; c++) {
                ItemStack s = grid[r * 3 + c];
                if (s.isEmpty()) {
                    sb.append(' ');
                } else {
                    Character ch = keys.get(s.getItem());
                    if (ch == null) { ch = next++; keys.put(s.getItem(), ch); }
                    sb.append(ch);
                }
            }
            pattern.add(sb.toString());
        }

        JsonObject key = new JsonObject();
        for (Map.Entry<Item, Character> e : keys.entrySet()) {
            key.add(String.valueOf(e.getValue()), itemJson(e.getKey()));
        }

        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:crafting_shaped");
        o.add("pattern", pattern);
        o.add("key", key);
        o.add("result", resultJson(target, count));
        return o;
    }

    private static JsonObject buildShapeless(Item target, int count, ItemStack[] grid) {
        JsonArray ing = new JsonArray();
        for (ItemStack s : grid) if (!s.isEmpty()) ing.add(itemJson(s.getItem()));
        if (ing.size() == 0) throw new IllegalStateException("a grade está vazia.");
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:crafting_shapeless");
        o.add("ingredients", ing);
        o.add("result", resultJson(target, count));
        return o;
    }

    private static JsonObject itemJson(Item item) {
        JsonObject o = new JsonObject();
        o.addProperty("item", ForgeRegistries.ITEMS.getKey(item).toString());
        return o;
    }

    private static JsonObject resultJson(Item item, int count) {
        JsonObject o = itemJson(item);
        if (count > 1) o.addProperty("count", count);
        return o;
    }

    // ---------- arquivos do datapack ----------

    private static Path packRoot(MinecraftServer server) {
        return server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
    }

    private static void ensurePack(Path root) throws IOException {
        Files.createDirectories(root);
        Path mcmeta = root.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            JsonObject pack = new JsonObject();
            pack.addProperty("pack_format", 15);
            pack.addProperty("description", "Receitas editadas dentro do jogo");
            JsonObject o = new JsonObject();
            o.add("pack", pack);
            Files.writeString(mcmeta, GSON.toJson(o));
        }
    }

    /** Desativa receitas existentes que produzem o item, sobrescrevendo o mesmo ID com uma condição falsa. */
    private static int disableOriginals(MinecraftServer server, Path root, Item target, boolean allTypes) throws IOException {
        int n = 0;
        ResourceLocation targetId = ForgeRegistries.ITEMS.getKey(target);
        for (Recipe<?> r : new ArrayList<>(server.getRecipeManager().getRecipes())) {
            ResourceLocation id = r.getId();
            if (id.getNamespace().equals(PACK)) continue;
            if (!allTypes && r.getType() != RecipeType.CRAFTING) continue;
            ItemStack out;
            try {
                out = r.getResultItem(server.registryAccess());
            } catch (Exception e) {
                continue;
            }
            if (out.isEmpty() || out.getItem() != target) continue;

            JsonObject cond = new JsonObject();
            cond.addProperty("type", "forge:false");
            JsonArray conds = new JsonArray();
            conds.add(cond);
            JsonObject o = new JsonObject();
            o.add("conditions", conds);
            o.addProperty(MARK, targetId.toString());
            o.addProperty(KIND, "override");

            Path f = root.resolve("data").resolve(id.getNamespace()).resolve("recipes").resolve(id.getPath() + ".json");
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(o));
            n++;
        }
        return n;
    }

    /** Apaga arquivos criados por este mod para o item. kind == null apaga todos os tipos. */
    private static void deleteMarked(Path root, String itemId, String kind) throws IOException {
        Path data = root.resolve("data");
        if (!Files.exists(data)) return;
        List<Path> files;
        try (Stream<Path> w = Files.walk(data)) {
            files = w.filter(p -> p.toString().endsWith(".json")).toList();
        }
        for (Path f : files) {
            try {
                JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                if (!o.has(MARK) || !o.get(MARK).getAsString().equals(itemId)) continue;
                if (kind != null && !(o.has(KIND) && o.get(KIND).getAsString().equals(kind))) continue;
                Files.delete(f);
            } catch (RuntimeException ignored) {
                // arquivo que não é nosso
            }
        }
    }

    // ---------- recarregar ----------

    private static void recarregar(MinecraftServer server) {
        PackRepository repo = server.getPackRepository();
        repo.reload();
        List<String> sel = new ArrayList<>(repo.getSelectedIds());
        String id = "file/" + PACK;
        if (!sel.contains(id) && repo.getAvailableIds().contains(id)) sel.add(id);
        server.reloadResources(sel);
    }
}
