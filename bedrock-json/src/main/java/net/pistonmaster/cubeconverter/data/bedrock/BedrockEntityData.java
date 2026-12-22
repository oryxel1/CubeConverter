package net.pistonmaster.cubeconverter.data.bedrock;

public final class BedrockEntityData extends BedrockActorData {
    private BedrockEntityData(ActorBuilder<BedrockEntityData> builder) {
        super(builder);
    }

    public static ActorBuilder<BedrockEntityData> builder(String identifier) {
        return new ActorBuilder<>(identifier, BedrockEntityData::new);
    }
}
