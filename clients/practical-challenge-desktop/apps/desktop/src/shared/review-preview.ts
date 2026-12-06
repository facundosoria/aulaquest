import type { ApiDiscovery, ApiRequest, ApiResponse, ApiState, ApiStatus } from './api';

/**
 * The preview window of reviewer mode. It is a sandboxed window with one narrow preload: the tabs
 * it shows and the Postman-style client of the reviewed backend. It never receives the review
 * token, the platform session or the file tree; the API calls are proxied by main to the loopback
 * port the review gateway published.
 */
export interface ReviewPreviewTab {
  /** `Frontend` for the browser dev server, otherwise the component alias and its technology. */
  readonly label: string;
  readonly origin: string;
  readonly path: string;
}

export interface ReviewPreviewTabs {
  readonly tabs: readonly ReviewPreviewTab[];
  /** Whether the submission has a backend the API client can reach. */
  readonly api: boolean;
}

/** The API client bridge the preview renderer consumes, over the preview preload. */
export interface ReviewPreviewApiClient {
  apiStatus(): Promise<ApiStatus>;
  apiEndpoints(): Promise<ApiDiscovery>;
  apiSend(request: ApiRequest): Promise<ApiResponse>;
  apiCancel(): Promise<void>;
  apiChoose(id: string): Promise<void>;
  apiSelect(id: string): Promise<void>;
  onApiState(listener: (state: ApiState) => void): () => void;
}

/** IPC channels of the preview window. Every handler checks the sender is that window. */
export const REVIEW_PREVIEW_CHANNELS = {
  tabs: 'review-preview:tabs',
  apiStatus: 'review-preview:api-status',
  apiEndpoints: 'review-preview:api-endpoints',
  apiSend: 'review-preview:api-send',
  apiCancel: 'review-preview:api-cancel',
  apiChoose: 'review-preview:api-choose',
  apiSelect: 'review-preview:api-select',
} as const;
