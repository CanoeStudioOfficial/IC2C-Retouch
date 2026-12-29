package com.canoestudio.ic2cretouch;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.internal.Streams;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runtime hooks called from the coremod transformer.
 *
 * <p>Keeps IC2Classic's generated recipe config JSON files bounded, tracks
 * registered recipe IDs, and batches configuration saves.</p>
 */
public final class RetouchHooks {

    private static final String CRAFTING_RECIPE_FILE = "ic2craftingRecipes.json";
    private static final String MACHINE_RECIPE_FILE = "ic2machineRecipes.json";

    private static final Set<String> ACTIVE_CRAFTING = new HashSet<String>();
    private static final Map<String, Set<String>> ACTIVE_MACHINE = new HashMap<String, Set<String>>();
    private static final ThreadLocal<String> CURRENT_MACHINE_TYPE = new ThreadLocal<String>();

    private static final Set<Configuration> PENDING_CONFIGS =
            Collections.newSetFromMap(new IdentityHashMap<Configuration, Boolean>());
    private static volatile long lastConfigChange;

    public RetouchHooks() {
    }

    public static void resetTracking() {
        ACTIVE_CRAFTING.clear();
        ACTIVE_MACHINE.clear();
        CURRENT_MACHINE_TYPE.remove();
    }

    public static void markCraftingActive(String id) {
        if (id != null) {
            ACTIVE_CRAFTING.add(id);
        }
    }

    public static void setCurrentMachineType(String type) {
        if (type == null) {
            CURRENT_MACHINE_TYPE.remove();
        } else {
            CURRENT_MACHINE_TYPE.set(type);
        }
    }

    public static void clearCurrentMachineType() {
        CURRENT_MACHINE_TYPE.remove();
    }

    public static void markMachineActive(String key) {
        String type = CURRENT_MACHINE_TYPE.get();
        if (type == null || key == null) {
            return;
        }
        Set<String> keys = ACTIVE_MACHINE.get(type);
        if (keys == null) {
            keys = new HashSet<String>();
            ACTIVE_MACHINE.put(type, keys);
        }
        keys.add(key);
    }

    /**
     * Iterative replacement for IC2Classic's recursive duplicate-ID search.
     */
    public static String getUniqueRecipeId(Set<String> ids, String base, int index) {
        int i = index;
        String candidate = i > 0 ? base + "_" + i : base;
        while (ids.contains(candidate)) {
            i++;
            candidate = base + "_" + i;
        }
        ids.add(candidate);
        markMachineActive(candidate);
        return candidate;
    }

    /**
     * Filters out crafting recipes that CraftTweaker removed from the Forge
     * recipe registry, so consumers of ClassicRecipes.advCrafting no longer see
     * stale IC2C recipes.
     */
    public static List filterAdvRecipes(List recipes) {
        List result = new ArrayList();
        if (recipes == null) {
            return result;
        }
        for (Object obj : recipes) {
            if (!(obj instanceof IRecipe)) {
                result.add(obj);
                continue;
            }
            IRecipe recipe = (IRecipe) obj;
            ResourceLocation name = recipe.getRegistryName();
            if (name != null && ForgeRegistries.RECIPES.getValue(name) == recipe) {
                result.add(obj);
            }
        }
        return result;
    }

    /**
     * Content-based ID for recipes loaded from customMachineRecipes.json, so
     * editing the list no longer shifts the IDs of following recipes.
     */
    public static String customRecipeId(JsonObject value) {
        int hash = value == null ? 0 : value.toString().hashCode();
        return "customRecipe_" + Integer.toHexString(hash);
    }

    public static JsonObject readJson(File file) {
        if (file == null || !file.exists()) {
            return new JsonObject();
        }
        try {
            String name = file.getName();
            if (CRAFTING_RECIPE_FILE.equals(name)) {
                return readFilteredObject(file, false);
            }
            if (MACHINE_RECIPE_FILE.equals(name)) {
                return readFilteredObject(file, true);
            }
            try (Reader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                JsonElement element = new JsonParser().parse(reader);
                if (element != null && element.isJsonObject()) {
                    return element.getAsJsonObject();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new JsonObject();
    }

    /**
     * Recipe files only need disabled (false) entries while loading; entries
     * with value true are defaults that will be written back when recipes are
     * registered. Skipping them prevents huge stale files from being loaded
     * into memory.
     */
    private static JsonObject readFilteredObject(File file, boolean nested) throws Exception {
        JsonObject result = new JsonObject();
        try (Reader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            JsonReader jsonReader = new JsonReader(reader);
            jsonReader.setLenient(true);
            jsonReader.beginObject();
            while (jsonReader.hasNext()) {
                String name = jsonReader.nextName();
                if (nested && jsonReader.peek() == JsonToken.BEGIN_OBJECT) {
                    JsonObject typeObject = new JsonObject();
                    jsonReader.beginObject();
                    while (jsonReader.hasNext()) {
                        String key = jsonReader.nextName();
                        JsonElement value = Streams.parse(jsonReader);
                        if (!isTrue(value)) {
                            typeObject.add(key, value);
                        }
                    }
                    jsonReader.endObject();
                    if (typeObject.size() > 0) {
                        result.add(name, typeObject);
                    }
                } else {
                    JsonElement value = Streams.parse(jsonReader);
                    if (!isTrue(value)) {
                        result.add(name, value);
                    }
                }
            }
            jsonReader.endObject();
        }
        return result;
    }

    public static void saveRecipeInfo(File baseFolder, JsonObject crafting, JsonObject machine) {
        if (baseFolder == null) {
            return;
        }
        if (crafting != null) {
            pruneCrafting(crafting);
            writeIfChanged(crafting, new File(baseFolder, CRAFTING_RECIPE_FILE));
        }
        if (machine != null) {
            pruneMachine(machine);
            writeIfChanged(machine, new File(baseFolder, MACHINE_RECIPE_FILE));
        }
    }

    private static void pruneCrafting(JsonObject obj) {
        Iterator<Map.Entry<String, JsonElement>> iterator = obj.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonElement> entry = iterator.next();
            if (isTrue(entry.getValue()) && !ACTIVE_CRAFTING.contains(entry.getKey())) {
                iterator.remove();
            }
        }
    }

    private static void pruneMachine(JsonObject obj) {
        Iterator<Map.Entry<String, JsonElement>> typeIterator = obj.entrySet().iterator();
        while (typeIterator.hasNext()) {
            Map.Entry<String, JsonElement> typeEntry = typeIterator.next();
            if (!typeEntry.getValue().isJsonObject()) {
                continue;
            }
            Set<String> active = ACTIVE_MACHINE.get(typeEntry.getKey());
            JsonObject typeObject = typeEntry.getValue().getAsJsonObject();
            Iterator<Map.Entry<String, JsonElement>> iterator = typeObject.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, JsonElement> entry = iterator.next();
                if (isTrue(entry.getValue()) && (active == null || !active.contains(entry.getKey()))) {
                    iterator.remove();
                }
            }
            if (typeObject.size() == 0) {
                typeIterator.remove();
            }
        }
    }

    private static boolean isTrue(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        return primitive.isBoolean() && primitive.getAsBoolean();
    }

    private static void writeIfChanged(JsonObject obj, File file) {
        try {
            String content = toJsonString(obj);
            if (file.exists() && contentEquals(file, content)) {
                return;
            }
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
                writer.write(content);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String toJsonString(JsonObject obj) throws Exception {
        StringWriter stringWriter = new StringWriter();
        JsonWriter writer = new JsonWriter(stringWriter);
        writer.setIndent(" ");
        Streams.write(obj, writer);
        writer.close();
        return stringWriter.toString();
    }

    private static boolean contentEquals(File file, String content) {
        try (Reader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int offset = 0;
            int length = content.length();
            while (true) {
                int read = reader.read(buffer);
                if (read == -1) {
                    return offset == length;
                }
                if (offset + read > length) {
                    return false;
                }
                for (int i = 0; i < read; i++) {
                    if (buffer[i] != content.charAt(offset + i)) {
                        return false;
                    }
                }
                offset += read;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Replaces IC2Config.setValue(...)'s immediate Configuration.save() with a
     * batched save, so dragging a slider or syncing many values does not
     * rewrite ic2.cfg on every change.
     */
    public static void requestConfigSave(Configuration config) {
        if (config == null) {
            return;
        }
        synchronized (PENDING_CONFIGS) {
            PENDING_CONFIGS.add(config);
            lastConfigChange = System.currentTimeMillis();
        }
    }

    public static void flushConfigsNow() {
        List<Configuration> toSave;
        synchronized (PENDING_CONFIGS) {
            if (PENDING_CONFIGS.isEmpty()) {
                return;
            }
            toSave = new ArrayList<Configuration>(PENDING_CONFIGS);
            PENDING_CONFIGS.clear();
        }
        for (Configuration config : toSave) {
            try {
                config.save();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private static void flushIfIdle() {
        boolean shouldFlush;
        synchronized (PENDING_CONFIGS) {
            shouldFlush = !PENDING_CONFIGS.isEmpty()
                    && System.currentTimeMillis() - lastConfigChange >= 500L;
        }
        if (shouldFlush) {
            flushConfigsNow();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            flushIfIdle();
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            flushIfIdle();
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        flushConfigsNow();
    }

    public static BufferedImage readAndCloseImage(InputStream stream) throws IOException {
        if (stream == null) {
            return null;
        }
        try {
            return ImageIO.read(stream);
        } finally {
            stream.close();
        }
    }
}
