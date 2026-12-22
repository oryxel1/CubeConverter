package net.pistonmaster.cubeconverter.animation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ActorPlaybackTest {
    private final List<String> log = new ArrayList<>();
    private class Player extends ActorPlayback<Node,List<String>> {
        protected Node createState(String name) { return new Node(name); }
        protected void bindQueries(Node state) {}
        protected List<String> emptyPose() { return new ArrayList<>(); }
        protected void blend(List<String> pose, List<String> before, List<String> after, float t) {
            pose.add(before + "->" + after + "@" + t);
        }
    }
    private class Node extends ActorPlayback.State<List<String>> {
        final String name;
        Player child;
        Node(String name) { this.name = name; }
        protected void restartChildren() { if (child != null) child.restart(); }
        protected String transition() { return name.equals("idle") ? "walk" : null; }
        protected void enter() { log.add("+" + name); }
        protected void exit() { log.add("-" + name); }
        protected void effects() { log.add("fx " + name); }
        protected float blendDuration() { return 1; }
        protected boolean shortestPath() { return true; }
        protected void sample(float weight, List<String> pose) {
            if (child != null) child.advance("idle", true, 0, weight, true, pose);
            else pose.add(name);
        }
    }

    @Test void defersModernEntryAndBlendsBeforeDeliveringEffects() {
        var player = new Player();
        player.advance("idle", ActorPlayback.deferredEntry("1.18.10"), 0, 1, true, log);
        player.advance("idle", true, .25f, 1, true, log);
        assertEquals(List.of("+idle","idle","fx idle","-idle","+walk","[idle]->[walk]@0.25","fx walk"), log);
        player.advance("idle", true, 1, 1, true, log);
        assertEquals("walk", log.get(log.size()-1));
    }

    @Test void nestedPlayersKeepSelectionOnRestartAndCommandsOverrideTransitions() {
        var player = new Player();
        var child = new Player();
        player.state("root").child = child;
        child.select("command");
        player.advance("root", false, 0, 1, true, log);
        player.restart();
        player.advance("root", false, 0, 1, true, log);
        assertEquals(List.of("+root","+command","command","fx command","fx root","command"), log);
        player.reset();
        player.advance("idle", ActorPlayback.deferredEntry("1.18.9"), 1, 1, false, log);
        assertEquals("walk", player.current().name);
    }
}
