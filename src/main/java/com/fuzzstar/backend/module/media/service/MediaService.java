package com.fuzzstar.backend.module.media.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.MediaProperties;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.module.feed.entity.PostMediaEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMediaMapper;
import com.fuzzstar.backend.module.media.entity.MediaEntity;
import com.fuzzstar.backend.module.media.mapper.MediaMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * 图片上传。安全链路：魔数判型 → 读取文件头取宽高做解压炸弹预检 →
 * JPEG/PNG 整图重编码剥离 EXIF（含 GPS），GIF 无 EXIF 且重编码会丢动画帧故保留原样 → 落盘。
 */
@Service
public class MediaService {

    private record ImageKind(String ext, String mime, byte[] magic) {
    }

    private static final ImageKind JPEG = new ImageKind("jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
    private static final ImageKind PNG = new ImageKind("png", "image/png",
            new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
    private static final ImageKind GIF = new ImageKind("gif", "image/gif", new byte[]{'G', 'I', 'F'});

    private final MediaMapper mediaMapper;
    private final PostMediaMapper postMediaMapper;
    private final MediaProperties props;
    private final MemoryRateLimiter rateLimiter;

    public MediaService(MediaMapper mediaMapper, PostMediaMapper postMediaMapper,
                        MediaProperties props, MemoryRateLimiter rateLimiter) {
        this.mediaMapper = mediaMapper;
        this.postMediaMapper = postMediaMapper;
        this.props = props;
        this.rateLimiter = rateLimiter;
    }

    public record MediaView(long id, String url, String mime, long size, int width, int height) {
    }

    public MediaView upload(long userId, MultipartFile file) {
        if (!rateLimiter.tryAcquire("media:upload:" + userId, props.uploadWin(), props.uploadLimit())) {
            throw new BizException(ErrorCode.MEDIA_UPLOAD_LIMIT);
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择要上传的文件");
        }
        if (file.getSize() > props.maxBytes()) {
            throw new BizException(ErrorCode.MEDIA_TOO_LARGE);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "读取上传内容失败");
        }

        ImageKind kind = detectKind(bytes);
        Dimensions dim = readDimensions(bytes, kind);
        if (dim.width() > props.maxDim() || dim.height() > props.maxDim()) {
            throw new BizException(ErrorCode.MEDIA_DIMENSION_EXCEED);
        }
        byte[] stored = kind == GIF ? bytes : reencode(bytes, kind);

        String storageName = DateTimeFormatter.ofPattern("yyyy/MM").format(LocalDate.now())
                + "/" + UUID.randomUUID() + "." + kind.ext();
        Path target = basePath().resolve(storageName);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, stored);
        } catch (IOException e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "图片保存失败");
        }

        MediaEntity entity = new MediaEntity();
        entity.setUserId(userId);
        entity.setMime(kind.mime());
        entity.setExt(kind.ext());
        entity.setSize((long) stored.length);
        entity.setWidth(dim.width());
        entity.setHeight(dim.height());
        entity.setStorageName(storageName);
        entity.setCreatedAt(LocalDateTime.now());
        mediaMapper.insert(entity);
        return new MediaView(entity.getId(), "/media/" + storageName,
                kind.mime(), stored.length, dim.width(), dim.height());
    }

    public void delete(long userId, long mediaId) {
        MediaEntity entity = mediaMapper.selectById(mediaId);
        if (entity == null) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }
        if (!entity.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.MEDIA_NOT_OWNED);
        }
        if (postMediaMapper.selectCount(new LambdaQueryWrapper<PostMediaEntity>()
                .eq(PostMediaEntity::getMediaId, mediaId)) > 0) {
            throw new BizException(ErrorCode.MEDIA_IN_USE);
        }
        mediaMapper.deleteById(mediaId);
        try {
            Files.deleteIfExists(basePath().resolve(entity.getStorageName()));
        } catch (IOException e) {
            // 文件删除失败不影响记录清理，落盘孤儿文件由定期清理兜底
        }
    }

    /** 供 Feed 模块按 id 批量取元数据 */
    public List<MediaEntity> listByIds(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return mediaMapper.selectBatchIds(ids);
    }

    private record Dimensions(int width, int height) {
    }

    private ImageKind detectKind(byte[] bytes) {
        ImageKind[] kinds = {JPEG, PNG, GIF};
        for (ImageKind kind : kinds) {
            if (startsWith(bytes, kind.magic())) {
                return kind;
            }
        }
        throw new BizException(ErrorCode.MEDIA_NOT_IMAGE);
    }

    private boolean startsWith(byte[] bytes, byte[] magic) {
        if (bytes.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (bytes[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    /** 只解析文件头拿宽高，超限图片在整图解码前就拒绝，防内存耗尽 */
    private Dimensions readDimensions(byte[] bytes, ImageKind kind) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            ImageReader reader = ImageIO.getImageReaders(in).next();
            try {
                reader.setInput(in);
                return new Dimensions(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new BizException(ErrorCode.MEDIA_NOT_IMAGE);
        }
    }

    /** 整图解码后重新编码，顺带抹掉全部元信息 */
    private byte[] reencode(byte[] bytes, ImageKind kind) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                throw new BizException(ErrorCode.MEDIA_NOT_IMAGE);
            }
            BufferedImage clean = new BufferedImage(
                    source.getWidth(), source.getHeight(),
                    kind == JPEG ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = clean.createGraphics();
            g.drawImage(source, 0, 0, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            boolean ok = ImageIO.write(clean, kind.ext(), out);
            if (!ok) {
                throw new BizException(ErrorCode.MEDIA_NOT_IMAGE);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(ErrorCode.MEDIA_NOT_IMAGE);
        }
    }

    private Path basePath() {
        return Path.of(props.baseDir() == null ? "./data/media" : props.baseDir())
                .toAbsolutePath().normalize();
    }
}
