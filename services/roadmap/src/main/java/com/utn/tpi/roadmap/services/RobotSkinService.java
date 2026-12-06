package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.market.MarketRobotSkinsClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.RobotSkin;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Skin del robot que lleva equipada cada alumno. La skin se guarda como la variante
 * {@code robot_variant} del avatar global, y solo se escribe por acá: el guardado
 * genérico del avatar la conserva. La azul es libre; las demás se equipan solo si
 * Market confirma la posesión. Este servicio no abre transacción: la consulta a
 * Market va antes y fuera de la transacción de escritura.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RobotSkinService {

    /** Avatar global del alumno, donde vive la variante. */
    private final StudentAvatarService avatars;

    /** Posesión de skins según Market. */
    private final MarketRobotSkinsClient market;

    /**
     * Skin equipada. No depende de la mascota elegida: sin avatar, o con una variante
     * desconocida, es la azul.
     * @param studentId alumno
     * @return la skin equipada
     */
    public RobotSkin equippedOf(UUID studentId) {
        return RobotSkin.fromVariant(avatars.robotVariantOf(studentId));
    }

    /**
     * Equipa una skin. Es idempotente: equipar la que ya está puesta no cambia nada.
     * @param studentId alumno dueño de la skin; sale del token o de la ruta de servicio
     * @param skinId identificador pedido, por ejemplo {@code ROBOT_SKIN_GOLD}
     * @return la skin equipada
     * @throws ApiException 400 si la skin no existe, 403 si no la posee, 503 si Market no responde
     */
    public RobotSkin equip(UUID studentId, String skinId) {
        RobotSkin skin = RobotSkin.fromSkinId(skinId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "robot-skin-unknown"));
        if (skin.isPaid() && !market.ownedBy(studentId).contains(skin)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "robot-skin-not-owned");
        }
        avatars.writeRobotVariant(studentId, skin.toVariant());
        return skin;
    }
}
