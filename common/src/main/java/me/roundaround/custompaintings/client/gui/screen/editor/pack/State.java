package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorTextures;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData.Painting;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLocation;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.trove.observable.Computed;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.resources.Identifier;

public class State implements AutoCloseable {
  private final ArrayList<Observable<?>> observables = new ArrayList<>();
  private final ArrayList<Subscription> subscriptions = new ArrayList<>();

  private final UUID uuid;
  private final @Nullable String sourceLegacyPack;
  private final byte @Nullable [] iconPng;

  private boolean batching;
  public final Subject<String> id = this.addObservable(Subject.of(""));
  public final Subject<String> name = this.addObservable(Subject.of(""));
  public final Subject<String> description = this.addObservable(Subject.of(""));
  public final Subject<Image> icon = this.addObservable(Subject.of(null));
  public final Subject<List<Painting>> paintings = this.addObservable(Subject.of(List.of()));
  public final Subject<List<Migration>> migrations = this.addObservable(Subject.of(List.of()));
  public final Subject<Integer> targetScale = this.addObservable(Subject.of(1));
  /** Where the pack was opened from or last saved to; null for a pack never saved. */
  public final Subject<PackLocation> location;

  /** Whether a field differs from the last save; false for a pack never saved, which has nothing to revert to. */
  public final Observable<Boolean> idDirty;
  public final Observable<Boolean> nameDirty;
  public final Observable<Boolean> descriptionDirty;
  public final Observable<Boolean> dirty;
  public final Observable<PackValidator.Result> validation;

  private final Subject<PackData> lastSaved;
  private final Observable<List<Image>> images;
  private final EditorTextures.Holder textures = new EditorTextures.Holder();

  public static final int UNDO_DEPTH = 50;
  private final ArrayDeque<PackData> undoStack = new ArrayDeque<>();
  private final ArrayDeque<PackData> redoStack = new ArrayDeque<>();
  public final Subject<Boolean> canUndo = this.addObservable(Subject.of(false));
  public final Subject<Boolean> canRedo = this.addObservable(Subject.of(false));
  /**
   * IDs of the paintings selected on the Paintings tab. Not part of the pack, so not part of undo, and
   * by ID so undoing a change to a selected painting keeps it selected.
   */
  public final Subject<List<String>> selection = this.addObservable(Subject.of(List.of()));
  private PackData snapshot;
  private @Nullable String lastEditKey;
  private boolean restoring = false;

  public State(@NotNull PackData pack, @Nullable PackLocation location) {
    this.uuid = pack.uuid();
    this.sourceLegacyPack = pack.sourceLegacyPack();
    this.iconPng = pack.iconPng();
    this.id.set(pack.id());
    this.name.set(pack.name());
    this.description.set(pack.description());
    this.icon.set(pack.icon());
    this.paintings.set(pack.paintings());
    this.migrations.set(pack.migrations());
    this.targetScale.set(pack.targetScale());
    this.location = this.addObservable(Subject.of(location));

    // A new or legacy pack starts clean too; with no location, Save still asks where.
    this.lastSaved = this.addObservable(Subject.of(pack));

    this.idDirty = this.addObservable(Computed.of(this.id, this.lastSaved,
        (id, lastSaved) -> lastSaved != null && !Objects.equals(id, lastSaved.id())));
    this.nameDirty = this.addObservable(Computed.of(this.name, this.lastSaved,
        (name, lastSaved) -> lastSaved != null && !Objects.equals(name, lastSaved.name())));
    this.descriptionDirty = this.addObservable(Computed.of(this.description, this.lastSaved,
        (description, lastSaved) -> lastSaved != null && !Objects.equals(description, lastSaved.description())));

    this.dirty = this.addObservable(Computed.of(
        this.id,
        this.name,
        this.description,
        this.icon,
        this.paintings,
        this.migrations,
        this.targetScale,
        this.lastSaved,
        (id, name, description, icon, paintings, migrations, targetScale, lastSaved) ->
            !this.getPack().equals(lastSaved)));

    this.validation = this.addObservable(Computed.of(
        this.id,
        this.paintings,
        this.targetScale,
        PackValidator::validate));

    this.images = this.addObservable(Computed.of(this.icon, this.paintings, (icon, paintings) -> {
      List<Image> images = new ArrayList<>();
      if (icon != null) {
        images.add(icon);
      }
      images.addAll(paintings.stream().map(Painting::image).toList());
      return images;
    }));

    this.subscriptions.add(this.images.subscribe(this.textures::hold));

    this.snapshot = this.getPack();
    this.subscriptions.add(this.id.subscribe(() -> this.onEdit("id")));
    this.subscriptions.add(this.name.subscribe(() -> this.onEdit("name")));
    this.subscriptions.add(this.description.subscribe(() -> this.onEdit("description")));
    this.subscriptions.add(this.targetScale.subscribe(() -> this.onEdit("targetScale")));
    this.subscriptions.add(this.icon.subscribe(() -> this.onEdit(null)));
    this.subscriptions.add(this.paintings.subscribe(() -> this.onEdit(null)));
    this.subscriptions.add(this.migrations.subscribe(() -> this.onEdit(null)));
    this.subscriptions.add(this.paintings.subscribe((paintings) -> {
      List<String> ids = paintings.stream().map(Painting::id).toList();
      List<String> kept = this.selection.get().stream().filter(ids::contains).toList();
      if (kept.size() != this.selection.get().size()) {
        this.selection.set(kept);
      }
    }));
  }

  public boolean isSelected(Painting painting) {
    return this.selection.get().contains(painting.id());
  }

  /** The selected paintings, in pack order. */
  public List<Painting> selectedPaintings() {
    List<String> selected = this.selection.get();
    return this.paintings.get().stream().filter((painting) -> selected.contains(painting.id())).toList();
  }

  public void setSelected(Painting painting, boolean selected) {
    List<String> current = this.selection.get();
    if (current.contains(painting.id()) == selected) {
      return;
    }
    ArrayList<String> next = new ArrayList<>(current);
    if (selected) {
      next.add(painting.id());
    } else {
      next.remove(painting.id());
    }
    this.selection.set(next);
  }

  public void select(List<Painting> paintings) {
    this.selection.set(paintings.stream().map(Painting::id).distinct().toList());
  }

  public void clearSelection() {
    this.selection.set(List.of());
  }

  public void removeSelected() {
    List<String> selected = this.selection.get();
    this.paintings.set(this.paintings.get().stream().filter((painting) -> !selected.contains(painting.id())).toList());
    this.selection.set(List.of());
  }

  /**
   * Records the pack as it was before each edit. Edits to the same text field in a row (a {@code key})
   * make one undo step, so typing a name doesn't take one undo per letter.
   */
  private void onEdit(@Nullable String key) {
    if (this.batching) {
      return;
    }
    PackData now = this.getPack();
    if (this.restoring || now.equals(this.snapshot)) {
      this.snapshot = now;
      return;
    }
    if (key == null || !key.equals(this.lastEditKey)) {
      this.undoStack.push(this.snapshot);
      while (this.undoStack.size() > UNDO_DEPTH) {
        this.undoStack.removeLast();
      }
    }
    this.redoStack.clear();
    this.lastEditKey = key;
    this.snapshot = now;
    this.updateHistoryFlags();
  }

  public void undo() {
    if (this.undoStack.isEmpty()) {
      return;
    }
    this.redoStack.push(this.getPack());
    this.restore(this.undoStack.pop());
  }

  public void redo() {
    if (this.redoStack.isEmpty()) {
      return;
    }
    this.undoStack.push(this.getPack());
    this.restore(this.redoStack.pop());
  }

  private void restore(PackData pack) {
    this.restoring = true;
    try {
      this.id.set(pack.id());
      this.name.set(pack.name());
      this.description.set(pack.description());
      this.icon.set(pack.icon());
      this.paintings.set(pack.paintings());
      this.migrations.set(pack.migrations());
      this.targetScale.set(pack.targetScale());
    } finally {
      this.restoring = false;
    }
    this.snapshot = this.getPack();
    this.lastEditKey = null;
    this.updateHistoryFlags();
  }

  private void updateHistoryFlags() {
    this.canUndo.set(!this.undoStack.isEmpty());
    this.canRedo.set(!this.redoStack.isEmpty());
  }

  @Override
  public void close() {
    this.subscriptions.forEach(Subscription::close);
    this.subscriptions.clear();

    this.observables.forEach(Observable::close);
    this.observables.clear();

    this.textures.close();
  }

  public PackData getPack() {
    Image icon = this.icon.get();
    return new PackData(
        this.uuid,
        this.id.get(),
        this.name.get(),
        this.description.get(),
        this.sourceLegacyPack,
        icon,
        icon == null ? null : this.iconPng,
        this.paintings.get(),
        this.migrations.get(),
        this.targetScale.get());
  }

  public @Nullable PackData getLastSaved() {
    return this.lastSaved.get();
  }

  public String getLastSavedId() {
    PackData lastSaved = this.getLastSaved();
    return lastSaved == null ? "" : lastSaved.id();
  }

  public String getLastSavedName() {
    PackData lastSaved = this.getLastSaved();
    return lastSaved == null ? "" : lastSaved.name();
  }

  public String getLastSavedDescription() {
    PackData lastSaved = this.getLastSaved();
    return lastSaved == null ? "" : lastSaved.description();
  }

  /** Records a successful save of {@code saved}, which may predate edits made while it was written. */
  public void markSaved(PackData saved, PackLocation location) {
    this.location.set(location);
    this.lastSaved.set(saved);
    // Saved IDs don't count towards equality, so a plain set would keep the old list; nothing visible
    // changed, so nobody needs telling. A painting renamed while the save was written keeps its old one.
    Set<String> savedIds = saved.paintings().stream().map(PackData.Painting::id).collect(Collectors.toSet());
    this.paintings.setWithNoEmit(this.paintings.get()
        .stream()
        .map((painting) -> savedIds.contains(painting.id()) ? painting.withSavedId(painting.id()) : painting)
        .toList());
    this.snapshot = this.getPack();
  }

  /** Makes the changes {@code changes} runs one undo step. */
  public void batch(Runnable changes) {
    this.batching = true;
    try {
      changes.run();
    } finally {
      this.batching = false;
    }
    this.onEdit(null);
  }

  public boolean isNew() {
    return this.location.get() == null;
  }

  public void setPainting(int paintingIndex, Painting painting) {
    List<Painting> srcPaintings = this.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= srcPaintings.size()) {
      return;
    }

    String oldId = srcPaintings.get(paintingIndex).id();
    List<String> selection = this.selection.get();
    if (!oldId.equals(painting.id()) && selection.contains(oldId)) {
      // The selection is kept by ID, so a renamed painting would otherwise drop out of it.
      this.selection.set(selection.stream().map((id) -> id.equals(oldId) ? painting.id() : id).distinct().toList());
    }

    List<Painting> paintings = new ArrayList<>(srcPaintings);
    paintings.set(paintingIndex, painting);
    this.paintings.set(paintings);
  }

  public void addPaintings(List<Painting> added) {
    if (added.isEmpty()) {
      return;
    }
    List<Painting> paintings = new ArrayList<>(this.paintings.get());
    paintings.addAll(added);
    this.paintings.set(paintings);
  }

  public void removePainting(int paintingIndex) {
    List<Painting> srcPaintings = this.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= srcPaintings.size()) {
      return;
    }

    List<Painting> paintings = new ArrayList<>(srcPaintings);
    paintings.remove(paintingIndex);
    this.paintings.set(paintings);
  }

  public void movePaintingUp(int paintingIndex) {
    List<Painting> srcPaintings = this.paintings.get();
    if (paintingIndex <= 0 || paintingIndex >= srcPaintings.size()) {
      return;
    }

    List<Painting> paintings = new ArrayList<>(srcPaintings);
    Painting painting = paintings.get(paintingIndex);
    paintings.set(paintingIndex, paintings.get(paintingIndex - 1));
    paintings.set(paintingIndex - 1, painting);
    this.paintings.set(paintings);
  }

  public void movePaintingDown(int paintingIndex) {
    List<Painting> srcPaintings = this.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= srcPaintings.size() - 1) {
      return;
    }

    List<Painting> paintings = new ArrayList<>(srcPaintings);
    Painting painting = paintings.get(paintingIndex);
    paintings.set(paintingIndex, paintings.get(paintingIndex + 1));
    paintings.set(paintingIndex + 1, painting);
    this.paintings.set(paintings);
  }

  private <O extends Observable<T>, T> O addObservable(O observable) {
    this.observables.add(observable);
    return observable;
  }

  public static Identifier getImageTextureId(Image image) {
    return EditorTextures.textureId(image);
  }
}
