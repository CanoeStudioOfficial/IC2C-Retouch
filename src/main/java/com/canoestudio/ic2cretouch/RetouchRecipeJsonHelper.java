package com.canoestudio.ic2cretouch;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.internal.Streams;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Keeps IC2Classic's generated recipe config JSON files bounded and avoids
 * needlessly rewriting them on every launch.
 */
public final class RetouchRecipeJsonHelper {

    private static final String CRAFTING_RECIPE_FILE = "ic2craftingRecipes.json";
    private static final String MACHINE_RECIPE_FILE = "ic2machineRecipes.json";

    private static final Set<String> ACTIVE_CRAFTING = new HashSet<String>();
    private static final Map<String, Set<String>> ACTIVE_MACHINE = new HashMap<String, Set<String>>();
    private static final ThreadLocal<String> CURRENT_MACHINE_TYPE = new ThreadLocal<String>();

    private RetouchRecipeJsonHelper() {
    }

    public static void reset() {
        ACTIVE_CRAFTING.clear();
        ACTIVE_MACHINE.clear();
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

    public static void pruneAndSaveCrafting(JsonObject obj, File file) {
        if (obj == null) {
            return;
        }
        Iterator<Map.Entry<String, JsonElement>> iterator = obj.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonElement> entry = iterator.next();
            if (isTrue(entry.getValue()) && !ACTIVE_CRAFTING.contains(entry.getKey())) {
                iterator.remove();
            }
        }
        writeIfChanged(obj, file);
    }

    public static void pruneAndSaveMachine(JsonObject obj, File file) {
        if (obj == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> typeEntry : obj.entrySet()) {
            Set<String> active = ACTIVE_MACHINE.get(typeEntry.getKey());
            if (active == null || !typeEntry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject typeObject = typeEntry.getValue().getAsJsonObject();
            Iterator<Map.Entry<String, JsonElement>> iterator = typeObject.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, JsonElement> entry = iterator.next();
                if (isTrue(entry.getValue()) && !active.contains(entry.getKey())) {
                    iterator.remove();
                }
            }
        }
        writeIfChanged(obj, file);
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
}
