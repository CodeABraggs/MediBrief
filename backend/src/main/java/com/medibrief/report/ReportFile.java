package com.medibrief.report;

import org.springframework.core.io.Resource;

/** An original report file ready to be sent back to the browser or app. */
public record ReportFile(Resource content, String contentType, String filename) {
}
