package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.network.ClientNetworking;
import me.roundaround.custompaintings.resource.ResourceUtil;
import me.roundaround.custompaintings.resource.library.PackInstaller;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.custompaintings.util.StringUtil;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;

/**
 * Copies a library pack into the worlds ticked here. Each world says what Install will do there, and what
 * a replaced copy loses.
 */
public class InstallScreen extends EditorScreen {
  private static final String KEY = "custompaintings.library.install.";
  private static final int COLUMN_WIDTH = 440;
  private static final int ICON_SIZE = 32;
  private static final int BOX_WIDTH = 20;
  private static final int FOOTER_BUTTON_WIDTH = 120;

  private record Checked(HashMap<String, PackInstaller.Comparison> found, HashSet<String> unreadable) {
  }

  private final PackLibrary.LibraryPack pack;
  private final EditorTextures.Holder icons = new EditorTextures.Holder();
  private final HashMap<String, PackInstaller.Comparison> comparisons = new HashMap<>();
  private final HashSet<String> failed = new HashSet<>();
  private final HashSet<String> ticked = new HashSet<>();
  private final long size;
  private final @Nullable Set<String> preselected;
  private @Nullable List<SaveList.World> worlds;
  private boolean loadFailed = false;
  private boolean installing = false;
  private double scroll = 0;

  private ThreeSectionLayoutWidget layout;
  private PanelList panel;
  private Button installButton;

  public InstallScreen(@NotNull ScreenParent parent, @NotNull Minecraft minecraft, PackLibrary.LibraryPack pack) {
    this(parent, minecraft, pack, null);
  }

  /** Opens with {@code worlds} ticked, rather than the open world. */
  public InstallScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      PackLibrary.LibraryPack pack,
      @Nullable Collection<String> worlds) {
    super(Component.translatable(KEY + "title", pack.name()), parent, minecraft);
    this.pack = pack;
    this.size = ResourceUtil.fileSize(pack.path());
    this.preselected = worlds == null ? null : Set.copyOf(worlds);
  }

  @Override
  public void added() {
    super.added();
    if (this.worlds == null) {
      this.loadWorlds();
    }
  }

  @Override
  public void removed() {
    super.removed();
    this.icons.close();
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.layout.addHeader(this.font, Component.translatable(this.installing ? KEY + "installing" : KEY + "hint"));
    this.panel = this.layout.addBody(new PanelList(this.minecraft),
        (parent, self) -> self.setSize(Math.min(COLUMN_WIDTH, parent.getWidth() - 2 * GuiUtil.PADDING),
            parent.getHeight()));
    this.installButton = this.layout.addFooter(Button.builder(Component.empty(), (button) -> this.install())
        .width(FOOTER_BUTTON_WIDTH)
        .build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, (button) -> this.onClose())
        .width(FOOTER_BUTTON_WIDTH)
        .build());
    this.layout.visitWidgets(this::addRenderableWidget);
    // Laid out first: wrapped text measures its height at the panel's width.
    this.layout.arrangeElements();

    this.fillPanel();
    this.panel.arrangeElements();
    this.panel.setScrollAmount(this.scroll);
    this.updateButtons();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuild();
    }
  }

  private void rebuild() {
    if (this.panel != null) {
      this.scroll = this.panel.getScrollAmount();
    }
    this.rebuildWidgets();
  }

  private void fillPanel() {
    if (this.size > PackInstaller.LARGE_PACK_BYTES) {
      this.panel.addText(this.font, Component.translatable(KEY + "large", StringUtil.formatBytes(this.size))
          .withColor(IssueMarks.WARNING_COLOR));
    }
    if (this.loadFailed) {
      this.panel.addText(this.font, Component.translatable(KEY + "failed"));
    } else if (this.worlds == null) {
      this.panel.addText(this.font, Component.translatable(KEY + "looking"));
    } else if (this.worlds.isEmpty()) {
      this.panel.addText(this.font, Component.translatable(KEY + "none"));
    } else {
      this.worlds.forEach(this::addWorld);
    }
  }

  private void addWorld(SaveList.World world) {
    PackInstaller.Comparison comparison = this.comparisons.get(world.id());
    boolean same = comparison != null && comparison.state() == PackInstaller.State.SAME;
    Checkbox box = Checkbox.builder(Component.empty(), this.font)
        .selected(this.ticked.contains(world.id()))
        .onValueChange((checkbox, value) -> {
          if (value) {
            this.ticked.add(world.id());
          } else {
            this.ticked.remove(world.id());
          }
          this.updateButtons();
        })
        .build();
    box.active = !this.installing && comparison != null && !same;

    Component text = this.worldText(world, comparison);
    LabelWidget label = LabelWidget.builder(this.font, text)
        .alignTextLeft()
        .alignTextCenterY()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .lineSpacing(1)
        .hideBackground()
        .showShadow()
        .build();

    int fixed = BOX_WIDTH + ICON_SIZE + 2 * (GuiUtil.PADDING / 2);
    this.panel.add((rowWidth) -> {
      // Wrapped narrower than the label: the row's padding and the scrollbar take some of its width.
      int width = Math.max(20, rowWidth - 4 * GuiUtil.PADDING - GuiUtil.SCROLLBAR_WIDTH - fixed);
      int lines = Math.max(1, this.font.split(text, width).size());
      int height = Math.max(ICON_SIZE, lines * (this.font.lineHeight + 1) - 1);
      label.setMaxLines(lines);
      label.setHeight(height);
      return height;
    }, new int[]{BOX_WIDTH, ICON_SIZE, 0}, box,
        new PackIconWidget(world.icon(), ICON_SIZE, PackIconWidget.UNKNOWN_WORLD), label);
  }

  private Component worldText(SaveList.World world, @Nullable PackInstaller.Comparison comparison) {
    MutableComponent text = Component.empty()
        .append(world.current() ? Component.translatable(KEY + "thisWorld", world.name()) : Component.literal(world.name()))
        .append("\n");
    if (this.failed.contains(world.id())) {
      return text.append(Component.translatable(KEY + "status.failed").withColor(IssueMarks.WARNING_COLOR));
    }
    if (comparison == null) {
      return text.append(Component.translatable(KEY + "status.checking"));
    }
    text.append(switch (comparison.state()) {
      case NOT_INSTALLED -> Component.translatable(KEY + "status.notInstalled");
      case SAME -> Component.translatable(KEY + "status.same").withColor(IssueMarks.OK_COLOR);
      case SOURCE_NEWER -> Component.translatable(KEY + "status.older");
      case COPY_NEWER -> Component.translatable(KEY + "status.newer").withColor(IssueMarks.WARNING_COLOR);
    });
    int dropped = comparison.dropped();
    if (dropped > 0 && comparison.state() != PackInstaller.State.SAME) {
      text.append("\n").append((dropped == 1
          ? Component.translatable(KEY + "dropped.one")
          : Component.translatable(KEY + "dropped", dropped)).withColor(IssueMarks.WARNING_COLOR));
    }
    return text;
  }

  private void updateButtons() {
    this.installButton.setMessage(Component.translatable(KEY + "install", this.ticked.size()));
    this.installButton.active = !this.installing && !this.ticked.isEmpty();
  }

  private void loadWorlds() {
    SaveList.load(this.minecraft).thenComposeAsync((worlds) -> {
      this.worlds = worlds;
      this.icons.hold(worlds.stream().map(SaveList.World::icon).filter((icon) -> icon != null).toList());
      this.refresh();
      return CompletableFuture.supplyAsync(() -> {
        HashMap<String, PackInstaller.Comparison> found = new HashMap<>();
        HashSet<String> unreadable = new HashSet<>();
        for (SaveList.World world : worlds) {
          try {
            found.put(world.id(), PackInstaller.compare(this.pack.path(), this.pack.id(), world.packsDir()));
          } catch (Exception e) {
            CustomPaintingsMod.LOGGER.warn("Couldn't compare {} with the copy in {}", this.pack.path(),
                world.packsDir(), e);
            unreadable.add(world.id());
          }
        }
        return new Checked(found, unreadable);
      }, Util.ioPool());
    }, this.minecraft).whenCompleteAsync((result, error) -> {
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't list worlds", rootCause(error));
        this.loadFailed = true;
      } else {
        this.comparisons.putAll(result.found());
        this.failed.addAll(result.unreadable());
        if (this.worlds != null) {
          this.worlds.stream()
              .filter((world) -> this.preselected == null ? world.current() : this.preselected.contains(world.id()))
              .filter((world) -> {
                PackInstaller.Comparison comparison = this.comparisons.get(world.id());
                return comparison != null && comparison.state() != PackInstaller.State.SAME;
              })
              .forEach((world) -> this.ticked.add(world.id()));
        }
      }
      this.refresh();
    }, this.minecraft);
  }

  private void refresh() {
    if (this.minecraft.gui.screen() == this && this.layout != null) {
      this.rebuild();
    }
  }

  private void install() {
    if (this.installing || this.ticked.isEmpty() || this.worlds == null) {
      return;
    }
    List<SaveList.World> targets = this.worlds.stream().filter((world) -> this.ticked.contains(world.id())).toList();
    boolean updating = targets.stream().allMatch((world) -> {
      PackInstaller.Comparison comparison = this.comparisons.get(world.id());
      return comparison != null && comparison.state() != PackInstaller.State.NOT_INSTALLED;
    });
    this.installing = true;
    this.rebuild();
    Path source = this.pack.path();
    CompletableFuture.supplyAsync(() -> {
      int installed = 0;
      boolean reload = false;
      for (SaveList.World world : targets) {
        try {
          PackInstaller.place(source, world.packsDir());
          installed++;
          reload |= world.current();
        } catch (Exception e) {
          CustomPaintingsMod.LOGGER.warn("Couldn't install {} into {}", source, world.packsDir(), e);
        }
      }
      if (reload) {
        ClientNetworking.sendReloadPacket();
      }
      return installed;
    }, Util.ioPool()).whenCompleteAsync((installed, error) -> {
      this.installing = false;
      int done = installed == null ? 0 : installed;
      if (done > 0) {
        EditorToasts.installed(this.minecraft, this.pack.name(), done, updating);
      }
      if (done < targets.size()) {
        EditorToasts.installFailed(this.minecraft, this.pack.name(), targets.size() - done);
      }
      if (this.minecraft.gui.screen() == this) {
        this.onClose();
      }
    }, this.minecraft);
  }
}
