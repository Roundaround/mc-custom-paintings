package me.roundaround.custompaintings.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.set.PackSelectScreen;
import me.roundaround.custompaintings.client.gui.screen.set.PaintingSelectScreen;
import me.roundaround.custompaintings.client.gui.widget.PackListWidget;
import me.roundaround.custompaintings.client.gui.widget.PaintingListWidget;
import me.roundaround.custompaintings.client.registry.ClientPaintingRegistry;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.ClientWorld;
import me.roundaround.trove.gametest.GameTestAssertionException;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Basic usage end to end in single player: a pack installed in the save's {@code custompaintings/}
 * folder reaches the client after a reload, placing a painting item opens the mod's picker instead
 * of choosing at random, and picking the pack then the painting and pressing Done assigns that
 * painting to the entity on the server, hitbox and all.
 */
@ClientGameTest
public class PlaceCustomPaintingClientTest implements ClientTest {
  private static final String PACK_ID = "testclientpack";
  private static final CustomId PAINTING = new CustomId(PACK_ID, "banner");

  @Override
  public void runTest(ClientTestContext context) {
    try (ClientWorld world = context.worldBuilder().creative().stopTime(true).create()) {
      installPack(world);
      world.runCommand("custompaintings reload");
      waitUntil(context, () -> ClientPaintingRegistry.getInstance().getPacks().containsKey(PACK_ID),
          "the pack never reached the client registry");

      BlockPos p = world.playerBlockPos();
      BlockPos wall = p.south(3);
      world.fill(wall.west(2).below(), wall.east(2).above(2), Blocks.STONE);
      world.setMainHandItem(Items.PAINTING);
      // The picker judges whether a painting fits from the client's blocks; wait for the wall to arrive.
      waitUntil(context, () -> world.getBlock(wall.east(2).above(2)) == Blocks.STONE && world.getBlock(wall.west(2).below()) == Blocks.STONE,
          "the wall never reached the client");

      world.lookAt(wall);
      context.waitTicks(2);
      // Explicit north face: a vertical face makes HangingEntityItem fail silently.
      context.runOnClient((mc) -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
          new BlockHitResult(Vec3.atCenterOf(wall), Direction.NORTH, wall, false)));
      waitUntil(context, () -> context.currentScreen() instanceof PackSelectScreen, () -> {
        String screen = String.valueOf(context.currentScreen());
        List<String> paintings = world.computeOnServerPlayer((player) ->
            player.level().getEntitiesOfClass(Painting.class, player.getBoundingBox().inflate(8)).stream()
                .map((e) -> e.getVariant().getRegisteredName() + "/" + e.custompaintings$getData().id()).toList());
        return "placing the painting did not open the picker; screen=" + screen + " paintings=" + paintings;
      });

      // The screen is set before its init() builds widgets; wait for the list, not the class.
      waitUntil(context, () -> context.widgets(PackListWidget.class).size() == 1, "the pack picker never built its list");
      PackListWidget packList = context.widgets(PackListWidget.class).getFirst();
      PackListWidget.Entry packEntry = context.computeOnClient((mc) -> {
        return packList.children().stream()
            .filter((entry) -> entry.getNarration().getString().contains("Client Pack"))
            .findFirst()
            .orElseThrow(() -> new GameTestAssertionException("the picker does not list the installed pack"));
      });
      context.runOnClient((mc) -> packEntry.mouseClicked(click(), false));
      context.waitForScreen(PaintingSelectScreen.class);
      waitUntil(context, () -> context.widgets(PaintingListWidget.class).size() == 1, "the painting picker never built its list");
      PaintingListWidget paintingList = context.widgets(PaintingListWidget.class).getFirst();
      PaintingListWidget.Entry paintingEntry = context.computeOnClient((mc) -> {
        return paintingList.children().stream()
            .filter((entry) -> PAINTING.equals(entry.getPaintingData().id()))
            .findFirst()
            .orElseThrow(() -> new GameTestAssertionException("the picker does not list " + PAINTING));
      });
      context.runOnClient((mc) -> paintingEntry.mouseClicked(click(), false));
      // Done only enables once the selection registers and the picker agrees the painting fits.
      waitUntil(context, () -> context.widgets(Button.class).stream().anyMatch(PlaceCustomPaintingClientTest::isActiveDone),
          () -> "Done never became active; buttons: " + context.widgets(Button.class).stream()
              .map((b) -> b.getMessage().getString() + (b.active ? "" : "(disabled)")).toList());
      context.clickButton(CommonComponents.GUI_DONE.getString());
      context.waitForScreen(null);

      waitUntil(context, () -> world.computeOnServerPlayer((player) -> {
        Painting painting = nearestPainting(player.level().getEntitiesOfClass(Painting.class, player.getBoundingBox().inflate(8)));
        return painting != null && PAINTING.equals(painting.custompaintings$getData().id());
      }), "the server painting never took the picked pack painting");

      world.runOnServerPlayer((player) -> {
        Painting painting = nearestPainting(player.level().getEntitiesOfClass(Painting.class, player.getBoundingBox().inflate(8)));
        PaintingData data = painting.custompaintings$getData();
        check(data.width() == 3 && data.height() == 1, "placed painting has the wrong size: " + data.width() + "x" + data.height());
        check(painting.getBoundingBox().getXsize() > 2.5, "hitbox did not match the 3-wide painting");
        check(painting.custompaintings$getEditor() == null, "the painting is still marked as being edited");
      });
    }
  }

  /** Write a one-painting pack into the open single-player save. */
  private static void installPack(ClientWorld world) {
    world.runOnServer((server) -> {
      Path dir = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID).resolve("test-client-pack");
      try {
        Files.createDirectories(dir.resolve("images"));
        Files.writeString(dir.resolve("custompaintings.json"), """
            {
              "id": "%s",
              "name": "Client Pack",
              "paintings": [
                {"id": "banner", "name": "Banner", "artist": "T. Ester", "width": 3, "height": 1}
              ]
            }
            """.formatted(PACK_ID));
        BufferedImage image = new BufferedImage(48, 16, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 48; x++) {
          for (int y = 0; y < 16; y++) {
            image.setRGB(x, y, 0xFF000000 | (x * 5) << 16 | (y * 15));
          }
        }
        ImageIO.write(image, "png", dir.resolve("images").resolve("banner.png").toFile());
      } catch (IOException e) {
        throw new GameTestAssertionException("could not install the test pack: " + e, e);
      }
    });
  }

  private static boolean isActiveDone(Button button) {
    return button.active && button.isVisible() && button.getMessage().getString().equals(CommonComponents.GUI_DONE.getString());
  }

  private static Painting nearestPainting(List<Painting> paintings) {
    return paintings.isEmpty() ? null : paintings.getFirst();
  }

  private static MouseButtonEvent click() {
    return new MouseButtonEvent(0, 0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
  }

  /** Poll from the test thread; the context helpers hop to the client thread themselves. */
  private static void waitUntil(ClientTestContext context, BooleanSupplier condition, String failure) {
    waitUntil(context, condition, () -> failure);
  }

  private static void waitUntil(ClientTestContext context, BooleanSupplier condition, Supplier<String> failure) {
    for (int i = 0; i < 200; i++) {
      if (condition.getAsBoolean()) {
        return;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException(failure.get());
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new GameTestAssertionException(message);
    }
  }
}
