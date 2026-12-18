package io.github.operagtx.stagecraft;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

final class Conversation extends Screen {
    private final long token;
    private final Protocol.Talk talk;
    private EditBox input;
    private int x,y;

    Conversation(long token, Protocol.Talk t) {
        super(Component.literal(t.name()));
        this.token = token;
        talk = t;
    }
    @Override protected void init() {
        x = width/2-146;
        y = height-136;
        if (talk.input()) {
            input = addRenderableWidget(new EditBox(font,x+10,y+72,272,18,Component.literal("Ответ")));
            input.setMaxLength(120);
            setInitialFocus(input);
            choice("Ответить",0,96);
        } else {
            choice(talk.first(),0,73);
            choice(talk.second(),1,96);
            if (talk.first().isBlank() && talk.second().isBlank()) choice("Закрыть",0,96);
        }
    }
    private void choice(String name,int n,int top) {
        if (name.isBlank()) return;
        addRenderableWidget(Button.builder(Component.literal(name), b -> {
            ClientPacketDistributor.sendToServer(new Protocol.Request(token,Protocol.Op.ANSWER,n,
                input == null ? "" : input.getValue()));
            onClose();
        }).bounds(x+10,y+top,272,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        g.fill(x,y,x+292,y+124,0xF5131E29);
        g.fill(x,y,x+3,y+124,0xFFE9B45F);
        g.text(font,title,x+10,y+9,0xFFFFCD78);
        g.textWithWordWrap(font,Component.literal(talk.text()),x+10,y+24,272,0xFFF2F4F8);
        super.extractRenderState(g,mx,my,dt);
    }
    @Override public boolean isPauseScreen() { return false; }
}
