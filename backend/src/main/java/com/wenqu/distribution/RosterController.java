package com.wenqu.distribution;

import com.wenqu.distribution.RosterService.ImportResult;
import com.wenqu.distribution.RosterService.InviteeView;
import com.wenqu.distribution.RosterService.RosterView;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 名单和一人一码（DST-11、12）、催答记录（DST-14），见 docs/接口约定.md。 */
@RestController
@RequestMapping("/api/v1")
public class RosterController {

    private final RosterService service;

    public RosterController(RosterService service) {
        this.service = service;
    }

    public record TextRequest(String text) {}

    public record RemindRequest(List<Long> ids) {}

    @GetMapping("/distributions/{id}/invitees")
    public RosterView list(@PathVariable Long id) {
        return service.list(id);
    }

    @PostMapping("/distributions/{id}/invitees/text")
    public ImportResult importText(@PathVariable Long id, @RequestBody TextRequest request) {
        return service.importText(id, request.text());
    }

    @PostMapping("/distributions/{id}/invitees/excel")
    public ImportResult importExcel(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        return service.importExcel(id, file);
    }

    @PostMapping("/distributions/{id}/invitees/remind")
    public RosterView remind(@PathVariable Long id, @RequestBody RemindRequest request) {
        return service.remind(id, request.ids());
    }

    @PostMapping("/invitees/{id}/revoke")
    public InviteeView revoke(@PathVariable Long id) {
        return service.setRevoked(id, true);
    }

    @PostMapping("/invitees/{id}/restore")
    public InviteeView restore(@PathVariable Long id) {
        return service.setRevoked(id, false);
    }

    @PostMapping("/invitees/{id}/reset-code")
    public InviteeView resetCode(@PathVariable Long id) {
        return service.resetCode(id);
    }

    @DeleteMapping("/invitees/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}
