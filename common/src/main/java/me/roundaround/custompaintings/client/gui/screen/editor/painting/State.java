package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.observable.Computed;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.network.chat.Component;

/**
 * One painting being edited. Its image is the original with the edit list applied; every change to
 * either goes through the undo history.
 */
public class State implements AutoCloseable {
  private final ArrayList<Observable<?>> observables = new ArrayList<>();
  private final ArrayList<Subscription> subscriptions = new ArrayList<>();
  private final ArrayDeque<Snapshot> undo = new ArrayDeque<>();
  private final ArrayDeque<Snapshot> redo = new ArrayDeque<>();
  // prefixes.get(i) is the original with the first i edits applied.
  private final ArrayList<Image> prefixes = new ArrayList<>();
  private List<EditOperation> cachedOperations = List.of();
  private Image cachedOriginal;
  private byte[] originalPng;
  private final @Nullable String savedId;
  // Counts Replace: undo and redo across one don't turn the painting.
  private int imageVersion;
  private final Function<String, Image> vanillaPaintings;
  // Frame changes in a row are one undo step, so dragging Grain doesn't fill the history.
  private boolean editingFrame;
  private FrameKey framedKey;
  private Image framedImage;

  public final Subject<String> id = this.addObservable(
      Subject.of(""));
  public final Subject<String> name = this.addObservable(
      Subject.of(""));
  public final Subject<String> artist = this.addObservable(
      Subject.of(""));
  public final Subject<Integer> blockWidth = this.addObservable(
      Subject.of(16));
  public final Subject<Integer> blockHeight = this.addObservable(
      Subject.of(16));
  /** The image the edits start from; null when the painting has no image. */
  public final Subject<Image> original = this.addObservable(
      Subject.of(null));
  public final Subject<List<EditOperation>> operations = this.addObservable(
      Subject.of(List.of()));
  /** Drawn after every edit; null for none. */
  public final Subject<Frame> frame = this.addObservable(
      Subject.of(null));
  public final Subject<Image> image = this.addObservable(
      Subject.of(null));
  public final Subject<Boolean> canUndo = this.addObservable(
      Subject.of(false));
  public final Subject<Boolean> canRedo = this.addObservable(
      Subject.of(false));
  /** Why the ID can't be saved, or null when it can. */
  public final Observable<Component> idProblem;

  /** The pack's target scale, which fit is judged against. */
  public final int targetScale;

  public State(@NotNull PackData.Painting painting, Set<String> otherIds, int targetScale) {
    this(painting, otherIds, targetScale, (id) -> null);
  }

  /** {@code vanillaPaintings}: a vanilla painting's texture by ID, for frames copied from one. */
  public State(
      @NotNull PackData.Painting painting,
      Set<String> otherIds,
      int targetScale,
      Function<String, Image> vanillaPaintings) {
    this.targetScale = targetScale;
    this.vanillaPaintings = vanillaPaintings;
    this.savedId = painting.savedId();
    PackData.Edits edits = painting.edits();
    this.originalPng = edits != null ? edits.originalPng() : painting.png();
    this.original.set(edits != null ? edits.original() : painting.image());
    this.operations.set(edits != null ? edits.operations() : List.of());
    this.frame.set(edits != null ? edits.frame() : null);
    this.id.set(painting.id());
    this.name.set(painting.name());
    this.artist.set(painting.artist());
    this.blockWidth.set(painting.blockWidth());
    this.blockHeight.set(painting.blockHeight());
    this.image.set(this.framed(this.imageAfter(this.operations.get().size())));
    this.subscriptions.add(Observable.subscribeAll(this.blockWidth, this.blockHeight,
        (width, height) -> this.image.set(this.framed(this.imageAfter(this.operations.get().size())))));

    this.idProblem = this.addObservable(Computed.of(this.id, (id) -> {
      Component problem = PackValidator.checkId(id);
      if (problem == null && otherIds.contains(id)) {
        problem = Component.translatable("custompaintings.editor.issue.id.taken");
      }
      return problem;
    }));
  }

  @Override
  public void close() {
    this.subscriptions.forEach(Subscription::close);
    this.subscriptions.clear();

    this.observables.forEach(Observable::close);
    this.observables.clear();
  }

  public PackData.Painting getPainting() {
    Image image = this.image.get();
    Image original = this.original.get();
    List<EditOperation> operations = this.operations.get();
    Frame frame = this.frame.get();
    return new PackData.Painting(
        this.id.get(),
        this.name.get(),
        this.artist.get(),
        this.blockWidth.get(),
        this.blockHeight.get(),
        image,
        Objects.equals(image, original) ? this.originalPng : null,
        original == null || (operations.isEmpty() && frame == null) ? null
            : new PackData.Edits(original, this.originalPng, operations, frame),
        this.savedId);
  }

  public boolean hasImage() {
    return this.original.get() != null && !this.original.get().isEmpty();
  }

  /**
   * The original with its first {@code count} edits applied, which is what edit {@code count} starts
   * from. Null when the painting has no image.
   */
  public @Nullable Image imageAfter(int count) {
    Image original = this.original.get();
    List<EditOperation> operations = this.operations.get();
    if (this.prefixes.isEmpty() || original != this.cachedOriginal) {
      this.prefixes.clear();
      this.prefixes.add(original);
      this.cachedOperations = List.of();
      this.cachedOriginal = original;
    }

    int same = 0;
    int shared = Math.min(operations.size(), this.cachedOperations.size());
    while (same < shared && operations.get(same).equals(this.cachedOperations.get(same))) {
      same++;
    }
    while (this.prefixes.size() > same + 1) {
      this.prefixes.removeLast();
    }

    int target = Math.clamp(count, 0, operations.size());
    for (int i = this.prefixes.size() - 1; i < target; i++) {
      Image previous = this.prefixes.get(i);
      this.prefixes.add(previous == null ? null : previous.apply(operations.get(i)));
    }
    this.cachedOperations = operations.subList(0, this.prefixes.size() - 1);
    return this.prefixes.get(target);
  }

  public void addOperation(EditOperation operation) {
    ArrayList<EditOperation> operations = new ArrayList<>(this.operations.get());
    operations.add(operation);
    this.setOperations(operations);
  }

  public void addOperations(List<? extends EditOperation> added) {
    if (added.isEmpty()) {
      return;
    }
    ArrayList<EditOperation> operations = new ArrayList<>(this.operations.get());
    operations.addAll(added);
    this.setOperations(operations);
  }

  public void replaceOperation(int index, EditOperation operation) {
    List<EditOperation> current = this.operations.get();
    if (index < 0 || index >= current.size() || current.get(index).equals(operation)) {
      return;
    }
    ArrayList<EditOperation> operations = new ArrayList<>(current);
    operations.set(index, operation);
    this.setOperations(operations);
  }

  public void removeOperation(int index) {
    List<EditOperation> current = this.operations.get();
    if (index < 0 || index >= current.size()) {
      return;
    }
    ArrayList<EditOperation> operations = new ArrayList<>(current);
    operations.remove(index);
    this.setOperations(operations);
  }

  /** Starts over from a new image; the edits made so far are cleared, which Undo brings back. */
  public void replaceImage(Image image, byte @Nullable [] png) {
    this.pushHistory();
    this.restore(new Snapshot(image, png, List.of(), this.imageVersion + 1, this.frame.get()));
  }

  /** Sets the frame, or takes it off with null. */
  public void setFrame(@Nullable Frame frame) {
    if (Objects.equals(frame, this.frame.get())) {
      return;
    }
    if (this.editingFrame) {
      this.redo.clear();
    } else {
      this.pushHistory();
    }
    this.restore(new Snapshot(this.original.get(), this.originalPng, this.operations.get(), this.imageVersion,
        frame));
    this.editingFrame = true;
  }

  public void undo() {
    if (this.undo.isEmpty()) {
      return;
    }
    this.editingFrame = false;
    this.redo.push(this.snapshot());
    this.restore(this.undo.pop());
  }

  public void redo() {
    if (this.redo.isEmpty()) {
      return;
    }
    this.editingFrame = false;
    this.undo.push(this.snapshot());
    this.restore(this.redo.pop());
  }

  private void setOperations(List<EditOperation> operations) {
    this.pushHistory();
    this.restore(new Snapshot(this.original.get(), this.originalPng, List.copyOf(operations), this.imageVersion,
        this.frame.get()));
  }

  private void pushHistory() {
    this.undo.push(this.snapshot());
    this.redo.clear();
    this.editingFrame = false;
  }

  private Snapshot snapshot() {
    return new Snapshot(this.original.get(), this.originalPng, this.operations.get(), this.imageVersion,
        this.frame.get());
  }

  /** The image with the frame drawn on, kept until the image, frame or block size changes. */
  private @Nullable Image framed(@Nullable Image base) {
    Frame frame = this.frame.get();
    if (base == null || base.isEmpty() || frame == null) {
      return base;
    }
    FrameKey key = new FrameKey(base, frame, this.blockWidth.get(), this.blockHeight.get());
    if (!key.equals(this.framedKey)) {
      Image vanilla = frame.source() == Frame.Source.VANILLA && frame.vanilla() != null
          ? this.vanillaPaintings.apply(frame.vanilla())
          : null;
      // A copied ring only fits a painting of its own size; otherwise the scheme stands in.
      if (vanilla != null && (vanilla.width() != key.blockWidth() * Frame.BLOCK_PIXELS
          || vanilla.height() != key.blockHeight() * Frame.BLOCK_PIXELS)) {
        vanilla = null;
      }
      this.framedImage = frame.apply(Image.Hashless.fromImage(base), key.blockWidth(), key.blockHeight(),
          vanilla == null ? null : Image.Hashless.fromImage(vanilla)).toImage();
      this.framedKey = key;
    }
    return this.framedImage;
  }

  private void restore(Snapshot snapshot) {
    boolean sameImage = snapshot.imageVersion() == this.imageVersion;
    boolean turned = (quarterTurns(this.operations.get()) - quarterTurns(snapshot.operations())) % 2 != 0;
    this.imageVersion = snapshot.imageVersion();
    this.originalPng = snapshot.originalPng();
    this.original.set(snapshot.original());
    this.operations.set(snapshot.operations());
    this.frame.set(snapshot.frame());
    // The painting turns with its image: a 2 × 1 painting rotated a quarter becomes 1 × 2, and back.
    if (sameImage && turned) {
      int width = this.blockWidth.get();
      this.blockWidth.set(this.blockHeight.get());
      this.blockHeight.set(width);
    }
    this.image.set(this.framed(this.imageAfter(snapshot.operations().size())));
    this.canUndo.set(!this.undo.isEmpty());
    this.canRedo.set(!this.redo.isEmpty());
  }

  private static int quarterTurns(List<EditOperation> operations) {
    int turns = 0;
    for (EditOperation operation : operations) {
      if (operation instanceof EditOperation.Rotate rotate) {
        turns += rotate.quarterTurns();
      }
    }
    return turns;
  }

  private <O extends Observable<T>, T> O addObservable(O observable) {
    this.observables.add(observable);
    return observable;
  }

  private record Snapshot(Image original, byte[] originalPng, List<EditOperation> operations, int imageVersion,
      Frame frame) {
  }

  private record FrameKey(Image base, Frame frame, int blockWidth, int blockHeight) {
  }
}
