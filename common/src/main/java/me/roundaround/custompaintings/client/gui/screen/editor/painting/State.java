package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;

import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.resources.Identifier;

public class State implements AutoCloseable {
  public static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "image_editor");

  private final ArrayList<Observable<?>> observables = new ArrayList<>();
  private final ArrayList<Subscription> subscriptions = new ArrayList<>();
  private final Image originalImage;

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
  public final Subject<Image> image = this.addObservable(
      Subject.of(null));
  public final Subject<List<Image.Operation>> operations = this.addObservable(
      Subject.of(List.of()));

  public State(@NotNull PackData.Painting painting) {
    this.originalImage = painting.image();
    this.id.set(painting.id());
    this.name.set(painting.name());
    this.artist.set(painting.artist());
    this.blockWidth.set(painting.blockWidth());
    this.blockHeight.set(painting.blockHeight());

    // A painting whose image file is missing from its pack has no image; there is nothing to apply
    // operations to, so the image stays null.
    this.subscriptions.add(this.operations.subscribe((operations) -> {
      this.image.set(this.originalImage == null ? null : this.originalImage.apply(operations));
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
    return new PackData.Painting(
        this.id.get(),
        this.name.get(),
        this.artist.get(),
        this.blockWidth.get(),
        this.blockHeight.get(),
        this.image.get());
  }

  public void addOperation(Image.Operation operation) {
    List<Image.Operation> srcOperations = this.operations.get();
    ArrayList<Image.Operation> operations = new ArrayList<>(srcOperations);
    operations.add(operation);
    this.operations.set(operations);
  }

  public void removeOperation(int index) {
    List<Image.Operation> srcOperations = this.operations.get();
    if (index < 0 || index >= srcOperations.size()) {
      return;
    }

    ArrayList<Image.Operation> operations = new ArrayList<>(srcOperations);
    operations.remove(index);
    this.operations.set(operations);
  }

  private <O extends Observable<T>, T> O addObservable(O observable) {
    this.observables.add(observable);
    return observable;
  }
}
