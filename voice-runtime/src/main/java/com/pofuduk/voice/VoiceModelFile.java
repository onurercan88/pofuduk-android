package com.pofuduk.voice;

import android.content.res.AssetManager;

import com.google.ai.edge.litert.Accelerator;
import com.google.ai.edge.litert.CompiledModel;
import com.google.ai.edge.litert.TensorBuffer;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One model file, run on the phone's processor. A file holds its graph in several sizes ("signatures"); the buffers of a size are
 * made when it is first needed and kept. Slow, and for one thread at a time.
 */
public final class VoiceModelFile implements AutoCloseable {
    private static final class Buffers {
        final Map<String, TensorBuffer> inputs = new LinkedHashMap<>();
        final Map<String, TensorBuffer> outputs = new LinkedHashMap<>();
    }

    private final CompiledModel model;
    private final Map<String, Buffers> sizes = new HashMap<>();

    /**
     * @param asset read in place, so it must not be compressed in the APK (.tflite files are not)
     * @param packed where the weights are kept as the processor wants them. Made on first use; every size then shares them, and they
     *               are mapped instead of copied: a quarter of the memory.
     */
    public VoiceModelFile(AssetManager assets, String asset, int threads, String packed) throws Exception {
        CompiledModel.Options options = new CompiledModel.Options(Accelerator.CPU);
        options.setCpuOptions(new CompiledModel.CpuOptions(threads, null, packed));
        model = CompiledModel.Companion.create(assets, asset, options, null);
    }

    /**
     * @param inputs by name: {@code float[]} or {@code int[]}, exactly as long as the graph wants
     * @param outputs names of the wanted results, in the order they are returned
     */
    public float[][] run(String signature, Map<String, ?> inputs, String... outputs) throws Exception {
        Buffers buffers = sizes.get(signature);
        if (buffers == null) {
            buffers = new Buffers();
            sizes.put(signature, buffers);
            for (String name : inputs.keySet()) buffers.inputs.put(name, model.createInputBuffer(name, signature));
            for (String name : outputs) buffers.outputs.put(name, model.createOutputBuffer(name, signature));
        }
        for (Map.Entry<String, ?> input : inputs.entrySet()) {
            TensorBuffer buffer = buffers.inputs.get(input.getKey());
            if (input.getValue() instanceof int[] ints) buffer.writeInt(ints);
            else buffer.writeFloat((float[]) input.getValue());
        }
        model.run(buffers.inputs, buffers.outputs, signature);
        float[][] results = new float[outputs.length][];
        for (int i = 0; i < outputs.length; i++) results[i] = buffers.outputs.get(outputs[i]).readFloat();
        return results;
    }

    @Override
    public void close() {
        for (Buffers size : sizes.values()) {
            for (TensorBuffer buffer : size.inputs.values()) buffer.close();
            for (TensorBuffer buffer : size.outputs.values()) buffer.close();
        }
        sizes.clear();
        model.close();
    }
}
