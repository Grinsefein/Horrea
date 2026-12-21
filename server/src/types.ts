export interface FileRow {
  id: string;
  user_id: string;
  parent_id: string | null;
  name: string;
  is_folder: number;
  mime_type: string;
  size_bytes: number;
  storage_key: string | null;
  is_starred: number;
  is_spam: number;
  spam_at: number | null;
  is_trashed: number;
  trashed_at: number | null;
  version: number;
  created_at: number;
  updated_at: number;
  [key: string]: unknown;
}

export interface ShareRow {
  id: string;
  user_id: string;
  file_id: string;
  token: string;
  expires_at: number | null;
  password_hash?: string | null;
  created_at: number;
  [key: string]: unknown;
}

export interface UploadSessionRow {
  id: string;
  user_id: string;
  file_id: string;
  parent_id: string | null;
  name: string;
  mime_type: string;
  total_bytes: number;
  received_bytes: number;
  temp_path: string;
  created_at: number;
}

export interface VersionRow {
  id: string;
  file_id: string;
  user_id: string;
  version: number;
  storage_key: string;
  size_bytes: number;
  mime_type: string;
  created_at: number;
}

export interface PairCodeRow {
  code: string;
  user_id: string;
  expires_at: number;
}

export interface QuotaInfo {
  usedBytes: number;
  totalBytes: number;
  fileCount: number;
  folderCount: number;
}

export interface StorageCategoryItem {
  key: 'images' | 'videos' | 'pdfs' | 'audio' | 'documents' | 'archives' | 'other';
  label: string;
  color: string;
  bytes: number;
  fileCount: number;
  percent: number;
}

export interface StorageFileTypeItem {
  key: string;
  label: string;
  category: StorageCategoryItem['key'];
  color: string;
  bytes: number;
  fileCount: number;
  percent: number;
}

export interface StorageBreakdownResponse {
  usedBytes: number;
  activeUsedBytes: number;
  totalBytes: number;
  freeBytes: number;
  fileCount: number;
  folderCount: number;
  trashedBytes: number;
  trashedCount: number;
  spamBytes: number;
  spamCount: number;
  categories: StorageCategoryItem[];
  byFileType: StorageFileTypeItem[];
}

