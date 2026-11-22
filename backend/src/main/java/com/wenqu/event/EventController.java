package com.wenqu.event;

import com.wenqu.event.SurveyEvents.EventView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 问卷动态（EXT-05 的订阅者之一），概览页读它。 */
@RestController
@RequestMapping("/api/v1")
public class EventController {

    private final SurveyEvents events;

    public EventController(SurveyEvents events) {
        this.events = events;
    }

    @GetMapping("/surveys/{id}/events")
    public List<EventView> list(@PathVariable Long id, @RequestParam(required = false) Long before, @RequestParam(defaultValue = "50") int limit) {
        return events.list(id, before, limit);
    }
}
