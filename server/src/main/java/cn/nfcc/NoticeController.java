package cn.nfcc;

import java.io.IOException;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class NoticeController {
    private final NoticeStore notices;

    public NoticeController(NoticeStore notices) {
        this.notices = notices;
    }

    @GetMapping("/notices")
    public List<NoticeStore.Notice> published() {
        return notices.list(false);
    }

    @GetMapping("/notices/{id}")
    public NoticeStore.Notice article(@PathVariable String id) {
        return notices.get(id, false);
    }

    @GetMapping("/notices/images/{id}")
    public ResponseEntity<byte[]> image(@PathVariable String id) {
        NoticeStore.Image image = notices.image(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff").contentType(MediaType.parseMediaType(image.mediaType()))
                .body(image.bytes());
    }

    @GetMapping("/manage/notices")
    public List<NoticeStore.Notice> list() {
        return notices.list(true);
    }

    @GetMapping("/manage/notices/{id}")
    public NoticeStore.Notice detail(@PathVariable String id) {
        return notices.get(id, true);
    }

    @PostMapping("/manage/notices")
    public NoticeStore.Notice create(@RequestBody NoticeStore.Input input) {
        return notices.save(null, input);
    }

    @PutMapping("/manage/notices/{id}")
    public NoticeStore.Notice update(@PathVariable String id, @RequestBody NoticeStore.Input input) {
        return notices.save(id, input);
    }

    @DeleteMapping("/manage/notices/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, @RequestParam int version) {
        notices.delete(id, version);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = "/manage/notices/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Attachments.Photo upload(@RequestParam("file") MultipartFile file) throws IOException {
        return notices.upload(file);
    }
}
