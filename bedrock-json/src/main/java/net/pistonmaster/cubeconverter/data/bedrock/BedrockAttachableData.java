package net.pistonmaster.cubeconverter.data.bedrock;

public final class BedrockAttachableData extends BedrockActorData {
    private BedrockAttachableData(ActorBuilder<BedrockAttachableData> builder) {
        super(builder);
    }

    public static ActorBuilder<BedrockAttachableData> builder(String identifier) {
        return new ActorBuilder<>(identifier, BedrockAttachableData::new);
    }
}
