package br.com.vanep.vehicle.mapper;

import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.web.MediaUrl;
import br.com.vanep.vehicle.model.VehicleModel;
import org.jspecify.annotations.Nullable;

public final class VehiclePhotoUrls {

  private VehiclePhotoUrls() {}

  public static @Nullable String frontOf(VehicleModel vehicle) {
    return photoOf(vehicle, "photo-front", vehicle.getPhotoFront());
  }

  public static @Nullable String sideOf(VehicleModel vehicle) {
    return photoOf(vehicle, "photo-side", vehicle.getPhotoSide());
  }

  static @Nullable String photoOf(
      VehicleModel vehicle, String slot, @Nullable MediaFileModel media) {
    return MediaUrl.of("/api/vehicles", vehicle.getToken(), slot, media);
  }
}
