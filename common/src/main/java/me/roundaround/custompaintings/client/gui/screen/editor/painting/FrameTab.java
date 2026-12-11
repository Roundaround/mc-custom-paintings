package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.IntRect;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.observable.Observable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.CommonColors;

/**
 * A ring around the image like vanilla paintings have: its colours (measured vanilla schemes, the
 * painting's own, or a vanilla painting's ring copied), style, placement and grain.
 */
public class FrameTab extends PaintingTab {
  private static final String KEY = "custompaintings.editor.frame.";
  private static final int SELECTED_COLOR = 0xFFFFD65A;
  private static final int SWATCH_WIDTH = 3;

  private final PanelList panel;
  // What the controls were built for; only a change to these rebuilds them.
  private Built built;
  private Frame lastFrame;
  private CycleButton<Frame.Style> styleButton;
  private GrainSlider grainSlider;

  private record Built(boolean on, Frame.Source source, int blockWidth, int blockHeight, int panelWidth) {
  }

  public FrameTab(Minecraft client, State state) {
    super(client, state, Component.translatable(KEY + "tab"));
    this.panel = this.layout.add(new PanelList(client),
        (parent, self) -> self.setSize(parent.getInnerWidth(), parent.getInnerHeight()));

    this.subscriptions.add(Observable.subscribeAll(state.frame, state.blockWidth, state.blockHeight, state.image,
        (frame, width, height, image) -> this.refresh()));
  }

  @Override
  public void doLayout(net.minecraft.client.gui.navigation.ScreenRectangle tabArea) {
    super.doLayout(tabArea);
    // Wrapped text rows are as tall as the panel's width makes them.
    this.refresh();
  }

  private void refresh() {
    Frame frame = this.state.frame.get();
    if (frame != null) {
      this.lastFrame = frame;
    }
    Built layout = new Built(frame != null, frame == null ? null : frame.source(), this.state.blockWidth.get(),
        this.state.blockHeight.get(), this.panel.getWidth());
    if (!layout.equals(this.built)) {
      this.built = layout;
      this.rebuild(frame);
      return;
    }
    if (frame != null) {
      this.styleButton.setValue(frame.style());
      this.grainSlider.sync(frame.grain());
    }
  }

  private void rebuild(Frame frame) {
    this.panel.clearEntries();

    this.panel.add(Button.DEFAULT_HEIGHT, CycleButton.onOffBuilder(frame != null)
        .create(0, 0, 100, Button.DEFAULT_HEIGHT, Component.translatable(KEY + "frame"), (button, on) ->
            this.state.setFrame(on ? this.startingFrame() : null)));
    if (frame == null) {
      this.addText(Component.translatable(KEY + "off"));
      this.panel.arrangeElements();
      return;
    }

    this.panel.add(Button.DEFAULT_HEIGHT, CycleButton.builder(Frame.Source::label, frame.source())
        .withValues(Frame.Source.values())
        .withTooltip((source) -> Tooltip.create(Component.translatable(KEY + "source." + source.key() + ".hint")))
        .create(0, 0, 100, Button.DEFAULT_HEIGHT, Component.translatable(KEY + "source"), (button, source) ->
            this.state.setFrame(this.withSource(this.current(), source))));

    switch (frame.source()) {
      case SCHEME -> {
        Frame.Scheme[] schemes = Frame.Scheme.values();
        for (int i = 0; i < schemes.length; i += 2) {
          if (i + 1 < schemes.length) {
            this.panel.add(Button.DEFAULT_HEIGHT, new SchemeButton(schemes[i]), new SchemeButton(schemes[i + 1]));
          } else {
            this.panel.add(Button.DEFAULT_HEIGHT, new int[]{0, 0}, new SchemeButton(schemes[i]),
                this.panel.emptyCell());
          }
        }
      }
      case PAINTING -> {
      }
      case VANILLA -> {
        List<VanillaPaintings.Entry> matching = VanillaPaintings.matching(this.client, this.state.blockWidth.get(),
            this.state.blockHeight.get());
        if (matching.isEmpty()) {
          this.addText(Component.translatable(KEY + "noVanilla", this.state.blockWidth.get(),
              this.state.blockHeight.get()));
        } else {
          VanillaPaintings.Entry selected = matching.stream()
              .filter((entry) -> entry.id().equals(frame.vanilla()))
              .findFirst()
              .orElse(matching.getFirst());
          this.panel.add(Button.DEFAULT_HEIGHT, CycleButton.builder(VanillaPaintings.Entry::label, selected)
              .withValues(matching)
              .create(0, 0, 100, Button.DEFAULT_HEIGHT, Component.translatable(KEY + "vanilla"), (button, entry) ->
                  this.state.setFrame(this.current().withVanilla(entry.id()))));
        }
      }
    }

    this.styleButton = CycleButton.builder(Frame.Style::label, frame.style())
        .withValues(Frame.Style.values())
        .withTooltip((style) -> Tooltip.create(Component.translatable(KEY + "style." + style.key() + ".hint")))
        .create(0, 0, 100, Button.DEFAULT_HEIGHT, Component.translatable(KEY + "style"), (button, style) ->
            this.state.setFrame(this.current().withStyle(style)));
    this.panel.add(Button.DEFAULT_HEIGHT, this.styleButton);

    this.grainSlider = new GrainSlider(frame.grain());
    Button reroll = Button.builder(Component.translatable(KEY + "reroll"), (button) ->
            this.state.setFrame(this.current().withSeed(ThreadLocalRandom.current().nextLong())))
        .tooltip(Tooltip.create(Component.translatable(KEY + "reroll.hint")))
        .build();
    int rerollWidth = this.textRenderer.width(reroll.getMessage()) + 3 * GuiUtil.PADDING;
    // A copied ring is the vanilla painting's own, so there is no grain to set.
    boolean grained = frame.source() != Frame.Source.VANILLA;
    this.grainSlider.active = grained;
    reroll.active = grained;
    this.panel.add(Button.DEFAULT_HEIGHT, new int[]{0, rerollWidth}, this.grainSlider, reroll);

    this.panel.arrangeElements();
  }

  private Frame current() {
    return Objects.requireNonNullElseGet(this.state.frame.get(), this::startingFrame);
  }

  private Frame startingFrame() {
    return this.lastFrame != null ? this.lastFrame
        : Frame.defaults().withSeed(ThreadLocalRandom.current().nextLong());
  }

  /** Switching to a copied ring picks the first vanilla painting of this size, if there is one. */
  private Frame withSource(Frame frame, Frame.Source source) {
    Frame changed = frame.withSource(source);
    if (source == Frame.Source.VANILLA) {
      List<VanillaPaintings.Entry> matching = VanillaPaintings.matching(this.client, this.state.blockWidth.get(),
          this.state.blockHeight.get());
      boolean fits = matching.stream().anyMatch((entry) -> entry.id().equals(frame.vanilla()));
      if (!fits && !matching.isEmpty()) {
        changed = changed.withVanilla(matching.getFirst().id());
      }
    }
    return changed;
  }

  private LabelWidget addText(Component text) {
    return this.panel.addText(this.textRenderer, text);
  }

  /** A scheme's name beside a strip of its colours; the chosen one is outlined. */
  private class SchemeButton extends AbstractButton {
    private final Frame.Scheme scheme;

    SchemeButton(Frame.Scheme scheme) {
      super(0, 0, 80, Button.DEFAULT_HEIGHT, scheme.label());
      this.scheme = scheme;
    }

    private boolean selected() {
      Frame frame = FrameTab.this.state.frame.get();
      return frame != null && frame.scheme() == this.scheme;
    }

    @Override
    public void onPress(InputWithModifiers input) {
      FrameTab.this.state.setFrame(FrameTab.this.current().withScheme(this.scheme));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      this.extractDefaultSprite(context);
      int[] colors = this.scheme.colors();
      int left = this.getX() + 5;
      int top = this.getY() + 5;
      int bottom = this.getBottom() - 5;
      for (int i = 0; i < colors.length; i++) {
        context.fill(left + i * SWATCH_WIDTH, top, left + (i + 1) * SWATCH_WIDTH, bottom, colors[i]);
      }
      IntRect swatch = IntRect.byBounds(left, top, left + colors.length * SWATCH_WIDTH, bottom);
      GuiUtil.drawStrokedRectangle(context, swatch, CommonColors.BLACK, true);
      boolean selected = this.selected();
      int textLeft = swatch.right() + 4;
      context.text(FrameTab.this.textRenderer, this.getMessage(), textLeft,
          this.getY() + (this.getHeight() - 8) / 2, selected ? SELECTED_COLOR : GuiUtil.LABEL_COLOR);
      if (selected) {
        GuiUtil.drawStrokedRectangle(context, IntRect.fromWidget(this), SELECTED_COLOR);
      }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
      this.defaultButtonNarrationText(builder);
    }
  }

  private class GrainSlider extends AbstractSliderButton {
    GrainSlider(int grain) {
      super(0, 0, 100, Button.DEFAULT_HEIGHT, Component.empty(), grain / 100.0);
      this.updateMessage();
    }

    void sync(int grain) {
      if (Math.round(this.value * 100) != grain) {
        this.value = grain / 100.0;
        this.updateMessage();
      }
    }

    @Override
    protected void updateMessage() {
      this.setMessage(Component.translatable(KEY + "grain", Math.round(this.value * 100)));
    }

    @Override
    protected void applyValue() {
      Frame frame = FrameTab.this.state.frame.get();
      if (frame != null) {
        FrameTab.this.state.setFrame(frame.withGrain((int) Math.round(this.value * 100)));
      }
    }
  }
}
