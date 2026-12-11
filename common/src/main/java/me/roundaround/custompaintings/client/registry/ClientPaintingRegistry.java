package me.roundaround.custompaintings.client.registry;

import com.mojang.blaze3d.platform.NativeImage;
import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.PacksLoadedListener;
import me.roundaround.custompaintings.client.network.ClientNetworking;
import me.roundaround.custompaintings.client.texture.BasicTextureSprite;
import me.roundaround.custompaintings.client.texture.LoadingSprite;
import me.roundaround.custompaintings.client.texture.VanillaIconSprite;
import me.roundaround.custompaintings.client.toast.CustomSystemToasts;
import me.roundaround.custompaintings.client.toast.DownloadProgressToast;
import me.roundaround.custompaintings.config.CustomPaintingsConfig;
import me.roundaround.custompaintings.config.CustomPaintingsPerWorldConfig;
import me.roundaround.custompaintings.entity.decoration.painting.PackData;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.mixin.SpriteLoaderAccessor;
import me.roundaround.custompaintings.registry.CustomPaintingRegistry;
import me.roundaround.custompaintings.resource.PackIcons;
import me.roundaround.custompaintings.resource.ResourceUtil;
import me.roundaround.custompaintings.resource.file.FileUid;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.custompaintings.util.StringUtil;
import me.roundaround.trove.event.ClientLifecycle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class ClientPaintingRegistry extends CustomPaintingRegistry {
  public static final Identifier CUSTOM_PAINTING_TEXTURE_ID = Identifier.fromNamespaceAndPath(
      Constants.MOD_ID,
      "textures/atlas/paintings.png"
  );

  private static final Identifier PAINTING_BACK_ID = Identifier.withDefaultNamespace("back");
  private static final Identifier BACK_TEXTURE_ID = Identifier.withDefaultNamespace("textures/painting/back.png");
  private static final Identifier EARTH_TEXTURE_ID = Identifier.withDefaultNamespace("textures/painting/earth.png");
  private static final Identifier UNKNOWN_PACK_ID = Identifier.withDefaultNamespace("unknown_pack");
  private static final Identifier UNKNOWN_PACK_TEXTURE_ID =
      Identifier.withDefaultNamespace("textures/misc/unknown_pack.png");

  private static ClientPaintingRegistry instance = null;

  private final Minecraft client;
  private final ItemManager itemManager;
  private final TextureAtlas atlas;
  private final HashSet<CustomId> spriteIds = new HashSet<>();
  private final HashMap<CustomId, Image> cachedImages = new HashMap<>();
  private final HashSet<CustomId> neededImages = new HashSet<>();
  private final HashMap<CustomId, ImageChunkBuilder> imageBuilders = new HashMap<>();
  private final LinkedHashMap<CustomId, CompletableFuture<PaintingData>> pendingDataRequests = new LinkedHashMap<>();
  private final HashMap<CustomId, Boolean> finishedMigrations = new HashMap<>();

  private boolean atlasInitialized = false;
  private boolean packsReceived = false;
  private boolean cacheDirty = false;
  private long waitingForImagesTimer;
  private int imagesExpected;
  private int bytesExpected;
  private int imagesReceived;
  private int bytesReceived;

  private ClientPaintingRegistry(Minecraft client) {
    this.client = client;
    this.itemManager = ItemManager.getInstance();
    this.atlas = new TextureAtlas(CUSTOM_PAINTING_TEXTURE_ID);
    this.client.getTextureManager().register(this.atlas.location(), this.atlas);

    ClientLifecycle.onStop(() -> {
      if (Minecraft.getInstance() == this.client) {
        this.close();
      }
    });
  }

  public static ClientPaintingRegistry getInstance() {
    if (instance == null) {
      instance = new ClientPaintingRegistry(Minecraft.getInstance());
    }
    return instance;
  }

  @Override
  protected RegistryAccess getRegistryManager() {
    return this.client.level == null ? null : this.client.level.registryAccess();
  }

  @Override
  public void setPacks(HashMap<String, PackData> packsMap) {
    super.setPacks(packsMap);

    CustomPaintingsMod.LOGGER.info("{} painting metadata entries loaded", this.paintings.size());
    this.packsReceived = true;

    this.pendingDataRequests.forEach((id, future) -> future.complete(this.get(id)));
    this.pendingDataRequests.clear();

    this.clearUnknownMigrations();

    if (this.client != null && this.client.gui.screen() instanceof PacksLoadedListener screen) {
      screen.onPacksLoaded();
    }
  }

  @Override
  public void clear() {
    super.clear();

    this.packsReceived = false;
    this.cacheDirty = false;
    this.atlas.clearTextureData();
    this.spriteIds.clear();
    this.neededImages.clear();
    this.cachedImages.clear();
    this.imageBuilders.clear();
    this.pendingDataRequests.forEach((id, future) -> future.cancel(true));
    this.pendingDataRequests.clear();
    this.finishedMigrations.clear();
    this.imagesExpected = 0;
    this.bytesExpected = 0;
    this.imagesReceived = 0;
    this.bytesReceived = 0;
  }

  public Identifier getAtlasId() {
    return this.atlas.location();
  }

  public TextureAtlasSprite getMissingSprite() {
    try {
      return this.atlas.getSprite(MissingTextureAtlasSprite.getLocation());
    } catch (IllegalStateException e) {
      // In single player we will (usually) initialize the atlas before the first
      // render. In multiplayer and potentially in single player on slower PCs
      // however, first render could come before we receive the summary packet and
      // initialize the atlas. In those cases, atlas.getSprite throws an exception. If
      // it does, simply build the sprite atlas and try again.
      if (!this.atlasInitialized) {
        this.buildSpriteAtlas();
        return this.getMissingSprite();
      } else {
        throw new RuntimeException(e);
      }
    }
  }

  public TextureAtlasSprite getBackSprite() {
    return this.atlas.getSprite(PAINTING_BACK_ID);
  }

  public TextureAtlasSprite getSprite(CustomId id) {
    if (!this.spriteIds.contains(id)) {
      return this.getMissingSprite();
    }
    return this.atlas.getSprite(id.toIdentifier());
  }

  public TextureAtlasSprite getPackIcon(String packId) {
    CustomId id = PackIcons.customId(packId);
    if (!this.spriteIds.contains(id)) {
      return this.spriteIds.contains(CustomId.from(UNKNOWN_PACK_ID))
          ? this.atlas.getSprite(UNKNOWN_PACK_ID)
          : this.getMissingSprite();
    }
    return this.atlas.getSprite(id.toIdentifier());
  }

  public TextureAtlasSprite getSprite(PaintingData data) {
    if (data.isEmpty()) {
      return this.getBackSprite();
    }
    if (data.vanilla()) {
      ClientLevel world = this.client.level;
      if (world == null) {
        return this.getMissingSprite();
      }

      return this.client.getAtlasManager().getAtlasOrThrow(AtlasIds.PAINTINGS).getSprite(data.id().toIdentifier());
    }
    return this.getSprite(data.id());
  }

  public Map<CustomId, Boolean> getFinishedMigrations() {
    return Map.copyOf(this.finishedMigrations);
  }

  public void markMigrationFinished(CustomId id, boolean succeeded) {
    this.finishedMigrations.put(id, succeeded);
  }

  public void setFinishedMigrations(Map<CustomId, Boolean> finishedMigrations) {
    this.finishedMigrations.clear();
    this.finishedMigrations.putAll(finishedMigrations);
  }

  public void clearUnknownMigrations() {
    this.finishedMigrations.keySet().removeIf((id) -> !this.migrations.containsKey(id));
  }

  public void processSummary(
      List<PackData> packs,
      UUID serverId,
      String combinedImageHash,
      Map<CustomId, Boolean> finishedMigrations
  ) {
    boolean initialLoad = this.packsMap.isEmpty();
    if (initialLoad) {
      this.checkAndPromptForLegacyPacks();
    }

    this.setPacks(packs);
    this.setFinishedMigrations(finishedMigrations);
    this.initCacheAndSpriteAtlas(initialLoad, serverId, combinedImageHash);
  }

  private void setPacks(List<PackData> packsList) {
    HashMap<String, PackData> packs = new HashMap<>(packsList.size());
    packsList.forEach((pack) -> packs.put(pack.id(), pack));
    this.setPacks(packs);
  }

  private void checkAndPromptForLegacyPacks() {
    if (!this.client.isLocalServer() || CustomPaintingsConfig.getInstance().silenceAllConvertPrompts.getValue() ||
        CustomPaintingsPerWorldConfig.getInstance().silenceConvertPrompt.getValue()) {
      return;
    }

    LegacyPackConverter.checkForLegacyPacks(this.client).orTimeout(30, TimeUnit.SECONDS).thenAcceptAsync(
        (metas) -> {
          if (this.client.player == null) {
            return;
          }

          HashSet<String> alreadyLoaded = this.packsMap.values()
              .stream()
              .map(PackData::sourceLegacyPack)
              .filter((id) -> id.isPresent() && !id.get().isBlank())
              .map(Optional::get)
              .collect(Collectors.toCollection(HashSet::new));
          HashSet<String> legacyPacks = metas.stream()
              .map(Metadata::fileUid)
              .map(FileUid::stringValue)
              .collect(Collectors.toCollection(HashSet::new));
          legacyPacks.removeAll(alreadyLoaded);

          if (!legacyPacks.isEmpty()) {
            CustomSystemToasts.addLegacyPacksFound(this.client, legacyPacks.size());
          }
        }, this.client
    );
  }

  private void initCacheAndSpriteAtlas(boolean initialLoad, UUID serverId, String serverCombinedImageHash) {
    if (serverCombinedImageHash.equals(CustomPaintingsMod.EMPTY_HASH)) {
      this.clear();
      this.packsReceived = true;
      this.buildSpriteAtlas();
      return;
    }

    if (this.isHashCorrectAndAllImagesPresent(serverCombinedImageHash, this.images::containsKey)) {
      CustomPaintingsMod.LOGGER.info("All image info still valid, skipping re-fetching images");
      this.buildSpriteAtlas();
      return;
    }

    // TODO: Do I need to clear all these here?
    this.images.clear();
    this.cachedImages.clear();
    this.cacheDirty = false;

    this.combinedImageHash = serverCombinedImageHash;

    if (!this.usingCache()) {
      CustomPaintingsMod.LOGGER.info("Not using cache, requesting all images from server");
      ClientNetworking.sendHashesPacket(new HashMap<>(0));
      this.buildSpriteAtlas();
      return;
    }

    if (initialLoad) {
      CacheRead cacheRead = this.readCache(serverId);
      this.postCacheRead(cacheRead);
      return;
    }

    CompletableFuture.supplyAsync(() -> this.readCache(serverId), Util.ioPool())
        .thenAcceptAsync(this::postCacheRead, this.client);
  }

  private CacheRead readCache(UUID serverId) {
    if (!this.usingCache()) {
      return null;
    }

    return CacheManager.getInstance()
        .loadFromFile(serverId, ResourceUtil.getAllImageIds(this.packsMap.keySet(), this.paintings.keySet()));
  }

  private void postCacheRead(CacheRead cacheRead) {
    if (cacheRead == null) {
      CustomPaintingsMod.LOGGER.info("Cache was empty; requesting all images from server");
      this.cacheDirty = true;
      ClientNetworking.sendHashesPacket(Map.of());
    } else if (this.isHashCorrectAndAllImagesPresent(cacheRead.combinedHash(), cacheRead.images()::containsKey)) {
      CustomPaintingsMod.LOGGER.info("All images successfully pulled from cache; skipping server image download");
      this.images.clear();
      this.images.putAll(cacheRead.images());
    } else {
      CustomPaintingsMod.LOGGER.info("Requesting images from server");
      this.cacheDirty = true;
      this.cachedImages.putAll(cacheRead.images());
      ClientNetworking.sendHashesPacket(this.cachedImages.entrySet()
          .stream()
          .collect(Collectors.toMap(Map.Entry::getKey, (entry) -> entry.getValue().hash())));
    }

    this.buildSpriteAtlas();
  }

  private boolean isHashCorrectAndAllImagesPresent(String newCombinedHash, Predicate<CustomId> imageCheck) {
    if (!Objects.equals(newCombinedHash, this.combinedImageHash)) {
      return false;
    }

    HashSet<CustomId> neededIds = ResourceUtil.getAllImageIds(this.packsMap.keySet(), this.paintings.keySet());
    return neededIds.stream().allMatch(imageCheck);
  }

  public void trackExpectedPackets(List<CustomId> expectedIds, int imageCount, int byteCount) {
    if (expectedIds.isEmpty() || byteCount == 0) {
      CustomPaintingsMod.LOGGER.info(
          "Combined image hash is invalid, but all the individual images are fine. Rebuilding cache.");
      this.cacheDirty = true;
      this.cacheNewImages();
      this.buildSpriteAtlas();
      return;
    }

    CustomPaintingsMod.LOGGER.info("Expecting {} painting image(s) from server", expectedIds.size());
    this.waitingForImagesTimer = Util.getMillis();

    this.neededImages.clear();
    this.neededImages.addAll(expectedIds);
    this.imagesExpected = imageCount;
    this.bytesExpected = byteCount;

    if (this.client.player != null && !this.client.isLocalServer()) {
      DownloadProgressToast.add(this.client.gui.toastManager(), this.imagesExpected, this.bytesExpected);
    }

    this.copyInCachedImageData(Set.copyOf(expectedIds));
    this.buildSpriteAtlas();
  }

  public void setPaintingImage(CustomId id, Image image) {
    this.imagesReceived++;
    this.bytesReceived += image.getSize();

    DownloadProgressToast toast = DownloadProgressToast.get(this.client.gui.toastManager());
    if (toast != null) {
      toast.setReceived(this.imagesReceived, this.bytesReceived);
    }

    this.setFull(id, image);
  }

  public void setPaintingHeader(CustomId id, int width, int height, int totalChunks) {
    this.setPart(id, (builder) -> builder.set(width, height, totalChunks));
  }

  public void setPaintingChunk(CustomId id, int index, byte[] bytes) {
    this.bytesReceived += bytes.length;

    DownloadProgressToast toast = DownloadProgressToast.get(this.client.gui.toastManager());
    if (toast != null) {
      toast.setReceived(this.imagesReceived, this.bytesReceived);
    }

    this.setPart(id, (builder) -> builder.set(index, bytes));
  }

  public CompletableFuture<PaintingData> safeGet(CustomId id) {
    if (this.packsReceived) {
      return CompletableFuture.completedFuture(this.get(id));
    }

    CompletableFuture<PaintingData> future = new CompletableFuture<>();
    this.pendingDataRequests.put(id, future);
    return future;
  }

  private void close() {
    this.clear();
  }

  private void setPart(CustomId id, Function<ImageChunkBuilder, Boolean> setter) {
    ImageChunkBuilder builder = this.imageBuilders.computeIfAbsent(id, (identifier) -> new ImageChunkBuilder());
    if (setter.apply(builder)) {
      this.imagesReceived++;

      DownloadProgressToast toast = DownloadProgressToast.get(this.client.gui.toastManager());
      if (toast != null) {
        toast.setReceived(this.imagesReceived, this.bytesReceived);
      }

      this.setFull(id, builder.generate());
      this.imageBuilders.remove(id);
    }
  }

  private void setFull(CustomId id, Image image) {
    this.images.put(id, image);

    this.cacheDirty = true;
    this.neededImages.remove(id);

    if (!this.neededImages.isEmpty()) {
      return;
    }

    // TODO: Recreate the combined hash to validate all the images.

    CustomPaintingsMod.LOGGER.info("All painting images received from server. Refreshing sprite atlas...");
    this.buildSpriteAtlas();
    this.cacheNewImages();
    CustomPaintingsMod.LOGGER.info(
        "Painting images downloaded and sprite atlas refreshed in {}",
        StringUtil.formatDuration(Util.getMillis() - this.waitingForImagesTimer)
    );

    this.imagesExpected = 0;
    this.bytesExpected = 0;
    this.imagesReceived = 0;
    this.bytesReceived = 0;
  }

  private void buildSpriteAtlas() {
    this.images.keySet().removeIf((id) -> !this.isValidImageId(id));

    List<SpriteContents> sprites = new ArrayList<>();

    sprites.add(MissingTextureAtlasSprite.create());
    sprites.add(BasicTextureSprite.fetch(this.client, PAINTING_BACK_ID, BACK_TEXTURE_ID));
    sprites.add(BasicTextureSprite.fetch(this.client, UNKNOWN_PACK_ID, UNKNOWN_PACK_TEXTURE_ID));
    sprites.add(VanillaIconSprite.create(this.client, PackIcons.MINECRAFT_ICON_ID.toIdentifier(), "vanilla"));
    sprites.add(BasicTextureSprite.fetch(
        this.client,
        PackIcons.MINECRAFT_HIDDEN_ICON_ID.toIdentifier(),
        EARTH_TEXTURE_ID
    ));

    this.paintings.values().forEach((painting) -> this.getSpriteContents(painting).ifPresent(sprites::add));
    this.packsMap.keySet().forEach((packId) -> this.getSpriteContents(packId).ifPresent(sprites::add));

    this.atlas.upload(((SpriteLoaderAccessor) SpriteLoader.create(this.atlas)).invokeStitch(
        sprites,
        0,
        Util.backgroundExecutor()
    ));
    this.spriteIds.clear();
    this.spriteIds.addAll(sprites.stream().map(SpriteContents::name).map(CustomId::from).toList());

    long start = Util.getMillis();
    ArrayList<PaintingData> itemPaintings = new ArrayList<>(this.paintings.values());
    HashMap<CustomId, Image> itemImages = new HashMap<>(this.images);
    Consumer<PaintingData> addVanillaImage = (vanilla) -> {
      Image vanillaImage = loadVanillaPaintingImage(this.client, vanilla);
      if (vanillaImage == null || vanillaImage.pixels().length == 0) {
        return;
      }
      itemPaintings.add(vanilla);
      itemImages.put(vanilla.id(), vanillaImage);
    };
    this.getAllVanilla().forEach(addVanillaImage);
    this.getAllVanillaUnplaceable().forEach(addVanillaImage);
    this.itemManager.build(itemPaintings, itemImages::get);
    CustomPaintingsMod.LOGGER.info("Item manager build took {}", StringUtil.formatDuration(Util.getMillis() - start));

    this.atlasInitialized = true;

    if (this.client.gui.screen() instanceof PacksLoadedListener screen) {
      screen.onPackTexturesInitialized();
    }
  }

  private void copyInCachedImageData(Set<CustomId> invalidatedIds) {
    HashSet<CustomId> allIds = new HashSet<>();
    allIds.addAll(this.packsMap.keySet().stream().map(PackIcons::customId).toList());
    allIds.addAll(this.paintings.keySet());
    allIds.forEach((id) -> {
      if (invalidatedIds.contains(id)) {
        this.cachedImages.remove(id);
        return;
      }
      Image cachedImage = this.cachedImages.get(id);
      if (cachedImage == null) {
        return;
      }
      this.images.put(id, cachedImage);
    });
  }

  private void cacheNewImages() {
    if (!this.usingCache() || !this.neededImages.isEmpty() || !this.cacheDirty) {
      return;
    }

    final HashMap<CustomId, Image> images = new HashMap<>(this.images);
    final String combinedImageHash = this.combinedImageHash;
    CompletableFuture.supplyAsync(
        () -> {
          try {
            CacheManager.getInstance().saveToFile(images, combinedImageHash);
            return true;
          } catch (IOException e) {
            CustomPaintingsMod.LOGGER.warn(e);
            CustomPaintingsMod.LOGGER.warn("Failed to write images and metadata to cache.");
            return false;
          }
        }, Util.ioPool()
    ).thenAcceptAsync(
        (succeeded) -> {
          if (succeeded) {
            this.cacheDirty = false;
          }
        }, this.client
    );
  }

  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  private boolean isValidImageId(CustomId id) {
    return this.paintings.containsKey(id) ||
           (id.pack().equals(PackIcons.ICON_NAMESPACE) && this.packsMap.containsKey(id.resource()));
  }

  private static Image loadVanillaPaintingImage(Minecraft client, PaintingData painting) {
    Identifier paintingId = painting.id().toIdentifier();
    Identifier texturePath = Identifier.fromNamespaceAndPath(
        paintingId.getNamespace(),
        "textures/painting/" + paintingId.getPath() + ".png"
    );
    try (InputStream stream = client.getResourceManager().getResourceOrThrow(texturePath).open()) {
      return Image.read(stream);
    } catch (IOException e) {
      return null;
    }
  }

  private Optional<SpriteContents> getSpriteContents(PaintingData painting) {
    return this.getSpriteContents(
        painting.id(),
        this.images.get(painting.id()),
        painting.getScaledWidth(),
        painting.getScaledHeight()
    );
  }

  private Optional<SpriteContents> getSpriteContents(String packId) {
    CustomId id = PackIcons.customId(packId);
    return this.getSpriteContents(id, this.images.get(id), 16, 16);
  }

  private Optional<SpriteContents> getSpriteContents(CustomId id, Image image, int width, int height) {
    if (image == null || image.isEmpty()) {
      if (this.neededImages.contains(id)) {
        return Optional.of(LoadingSprite.generate(id.toIdentifier(), width, height));
      }
      return Optional.empty();
    }
    NativeImage nativeImage = image.toNativeImage();
    return Optional.of(new SpriteContents(
        id.toIdentifier(),
        new FrameSize(image.width(), image.height()),
        nativeImage
    ));
  }

  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  private boolean usingCache() {
    return CustomPaintingsConfig.getInstance().cacheImages.getValue() && !this.client.isLocalServer();
  }
}
