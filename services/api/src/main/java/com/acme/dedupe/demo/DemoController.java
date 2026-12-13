package com.acme.dedupe.demo;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示数据接口（仅用于本地演示与验收，生产环境应通过配置关闭或移除）。
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final DemoDataService demoDataService;

    public DemoController(DemoDataService demoDataService) {
        this.demoDataService = demoDataService;
    }

    /** 写入约 12 条相似商品：共享条码的同名同规格副本 + 少量条码/规格冲突副本。 */
    @PostMapping("/similar")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public DemoDataService.DemoResult addSimilar(@RequestParam(defaultValue = "12") int count) {
        return demoDataService.addSimilar(count);
    }

    /** 还原到写入相似数据之前的初始状态（清空业务数据并重建基础目录）。 */
    @PostMapping("/reset")
    @PreAuthorize("hasRole('ADMIN')")
    public DemoDataService.DemoResult reset() {
        return demoDataService.reset();
    }
}
