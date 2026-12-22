package net.pistonmaster.cubeconverter.parser.bedrock.data.impl;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockAttachableData;
import net.pistonmaster.cubeconverter.parser.bedrock.data.BedrockDataParser;
public class BedrockAttachableParser {
    public static BedrockAttachableData parse(final String json) {
        return BedrockDataParser.parseAttachable(json);
    }

    public static BedrockAttachableData parse(final JsonObject json) {
        return BedrockDataParser.parseAttachable(json);
    }
}
