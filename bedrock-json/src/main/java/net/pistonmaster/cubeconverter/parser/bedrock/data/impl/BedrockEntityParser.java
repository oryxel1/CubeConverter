package net.pistonmaster.cubeconverter.parser.bedrock.data.impl;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.parser.bedrock.data.BedrockDataParser;
public class BedrockEntityParser {
    public static BedrockEntityData parse(final String json) {
        return BedrockDataParser.parseEntity(json);
    }

    public static BedrockEntityData parse(final JsonObject json) {
        return BedrockDataParser.parseEntity(json);
    }
}
