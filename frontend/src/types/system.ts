/** Mirrors backend `com.finpilot.system.api.PingResponse`. */
export interface PingResponse {
  status: 'ok';
  service: string;
  /** ISO-8601 UTC instant. */
  time: string;
}

/** Spring Boot Actuator health (details are deliberately hidden by the backend). */
export interface HealthResponse {
  status: 'UP' | 'DOWN' | 'OUT_OF_SERVICE' | 'UNKNOWN';
  groups?: string[];
}
