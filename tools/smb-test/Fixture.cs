using System;
using System.Collections.Generic;
using System.Net;
using System.Reflection;
using SMBLibrary;
using SMBLibrary.Authentication.GSSAPI;
using SMBLibrary.Authentication.NTLM;
using SMBLibrary.Server;
using Info = SMBLibrary.FileInformationClass;
using FsInfo = SMBLibrary.FileSystemInformationClass;
using static SMBLibrary.NTStatus;

namespace LocalClipFixture
{
    public static class Fixture
    {
        private static bool Viewer(string name) =>
            string.Equals(name, "viewer", StringComparison.OrdinalIgnoreCase);

        public static SMBServer Start(int port, string source, string password, bool smb3)
        {
            if (port < 1024 || port > 65535) throw new ArgumentOutOfRangeException(nameof(port));
            var start = typeof(SMBServer).GetMethod("Start",
                BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public, null,
                new[] { typeof(IPAddress), typeof(SMBTransportType), typeof(int), typeof(bool),
                        typeof(bool), typeof(bool), typeof(TimeSpan?) }, null)
                ?? throw new MissingMethodException("SMBServer custom port overload unavailable.");

            if (string.IsNullOrWhiteSpace(password))
                throw new InvalidOperationException("A temporary password is required.");
            var auth = new IndependentNTLMAuthenticationProvider(name => Viewer(name) ? password : null);
            byte[] media = System.IO.File.ReadAllBytes(source);
            if (media.Length == 0) throw new InvalidOperationException("The test clip is empty.");
            var share = new FileSystemShare("Media", new ClipStore(media), CachingPolicy.NoCaching);
            share.AccessRequested += (_, e) =>
                e.Allow = Viewer(e.UserName) && (e.RequestedAccess & System.IO.FileAccess.Write) == 0;
            var server = new SMBServer(new SMBShareCollection { share }, new GSSProvider(auth));
            // SMBLibrary 1.5.8.1 orders the switches as SMB1, SMB2, SMB3.
            start.Invoke(server, new object[] { IPAddress.Loopback, SMBTransportType.DirectTCPTransport,
                                                port, false, true, smb3, null });
            return server;
        }
    }

    internal sealed class ClipStore : INTFileStore
    {
        private const string Folder = "Clips";
        private const string File = "Night train.webm";
        private const string ClipPath = Folder + "\\" + File;
        private static readonly DateTime Stamp = new DateTime(2025, 1, 1, 0, 0, 0, DateTimeKind.Utc);
        private readonly byte[] bytes;
        internal ClipStore(byte[] media) => bytes = media;

        private enum Entry { Root = 1, Clips, Video }
        private sealed class Open
        {
            internal readonly Entry Item;
            internal volatile bool Closed;
            internal Open(Entry item) => Item = item;
        }

        private static FileAttributes Attributes(Entry item) => item == Entry.Video
            ? FileAttributes.ReadOnly | FileAttributes.Archive : FileAttributes.Directory;
        private long Size(Entry item) => item == Entry.Video ? bytes.LongLength : 0;
        private long Allocation(Entry item) => (Size(item) + 4095) & ~4095L;

        public NTStatus CreateFile(out object handle, out FileStatus status, string path,
            AccessMask access, FileAttributes attributes, ShareAccess sharing,
            CreateDisposition disposition, CreateOptions options, SecurityContext context)
        {
            handle = null;
            status = FileStatus.FILE_DOES_NOT_EXIST;
            const FileAccessMask allowed = FileAccessMask.FILE_READ_DATA | FileAccessMask.FILE_READ_EA |
                FileAccessMask.FILE_READ_ATTRIBUTES | FileAccessMask.FILE_EXECUTE | FileAccessMask.READ_CONTROL |
                FileAccessMask.SYNCHRONIZE | FileAccessMask.GENERIC_READ | FileAccessMask.GENERIC_EXECUTE;
            if (disposition != CreateDisposition.FILE_OPEN || ((FileAccessMask)access & ~allowed) != 0 ||
                (options & (CreateOptions.FILE_DELETE_ON_CLOSE | CreateOptions.FILE_OPEN_BY_FILE_ID)) != 0)
                return STATUS_ACCESS_DENIED;

            // No SMB path ever reaches a filesystem API.
            if (path == null) return STATUS_OBJECT_NAME_NOT_FOUND;
            string key = path.Replace('/', '\\').Trim('\\');
            Entry item;
            if (key.Length == 0) item = Entry.Root;
            else if (key.Equals(Folder, StringComparison.OrdinalIgnoreCase)) item = Entry.Clips;
            else if (key.Equals(ClipPath, StringComparison.OrdinalIgnoreCase)) item = Entry.Video;
            else return STATUS_OBJECT_NAME_NOT_FOUND;

            if (item == Entry.Video && (options & CreateOptions.FILE_DIRECTORY_FILE) != 0)
                return STATUS_NOT_A_DIRECTORY;
            if (item != Entry.Video && (options & CreateOptions.FILE_NON_DIRECTORY_FILE) != 0)
                return STATUS_FILE_IS_A_DIRECTORY;
            handle = new Open(item);
            status = FileStatus.FILE_OPENED;
            return STATUS_SUCCESS;
        }

        public NTStatus CloseFile(object handle)
        {
            if (handle is not Open h || h.Closed) return STATUS_INVALID_HANDLE;
            h.Closed = true;
            return STATUS_SUCCESS;
        }

        public NTStatus ReadFile(out byte[] data, object handle, long offset, int count)
        {
            data = Array.Empty<byte>();
            if (handle is not Open h || h.Closed) return STATUS_INVALID_HANDLE;
            if (h.Item != Entry.Video) return STATUS_FILE_IS_A_DIRECTORY;
            if (offset < 0 || count < 0) return STATUS_INVALID_PARAMETER;
            if (count == 0) return STATUS_SUCCESS;
            if (offset >= bytes.LongLength) return STATUS_END_OF_FILE;
            int length = (int)Math.Min(count, bytes.LongLength - offset);
            data = new byte[length];
            Buffer.BlockCopy(bytes, (int)offset, data, 0, length);
            return STATUS_SUCCESS;
        }

        public NTStatus QueryDirectory(out List<QueryDirectoryFileInformation> result, object handle,
            string pattern, Info kind)
        {
            result = new List<QueryDirectoryFileInformation>();
            if (handle is not Open h || h.Closed) return STATUS_INVALID_HANDLE;
            if (h.Item == Entry.Video) return STATUS_NOT_A_DIRECTORY;
            Entry child = h.Item == Entry.Root ? Entry.Clips : Entry.Video;
            string name = child == Entry.Clips ? Folder : File;
            // SMBServer tracks the search cursor and reports end of enumeration.
            if (!string.IsNullOrEmpty(pattern) && pattern != "*.*" &&
                !System.IO.Enumeration.FileSystemName.MatchesWin32Expression(pattern, name, true))
                return STATUS_SUCCESS;

            long size = Size(child), allocation = Allocation(child);
            FileAttributes attrs = Attributes(child);
            QueryDirectoryFileInformation row = kind switch
            {
                Info.FileIdBothDirectoryInformation => new FileIdBothDirectoryInformation {
                    FileName = name, ShortName = "", FileId = (ulong)child, FileAttributes = attrs,
                    EndOfFile = size, AllocationSize = allocation, CreationTime = Stamp,
                    LastAccessTime = Stamp, LastWriteTime = Stamp, ChangeTime = Stamp },
                _ => null
            };
            if (row == null) return STATUS_INVALID_INFO_CLASS;
            result.Add(row);
            return STATUS_SUCCESS;
        }

        public NTStatus GetFileInformation(out FileInformation result, object handle, Info kind)
        {
            result = null;
            if (handle is not Open h || h.Closed) return STATUS_INVALID_HANDLE;
            Entry item = h.Item;
            long size = Size(item), allocation = Allocation(item);
            var attrs = Attributes(item);
            if (kind == Info.FileNetworkOpenInformation)
            {
                result = new FileNetworkOpenInformation {
                    FileAttributes = attrs, EndOfFile = size, AllocationSize = allocation,
                    CreationTime = Stamp, LastAccessTime = Stamp, LastWriteTime = Stamp, ChangeTime = Stamp };
                return STATUS_SUCCESS;
            }
            var all = new FileAllInformation();
            all.BasicInformation = new FileBasicInformation {
                CreationTime = new SetFileTime(Stamp), LastAccessTime = new SetFileTime(Stamp),
                LastWriteTime = new SetFileTime(Stamp), ChangeTime = new SetFileTime(Stamp),
                FileAttributes = attrs };
            all.StandardInformation = new FileStandardInformation {
                Directory = item != Entry.Video, NumberOfLinks = 1, EndOfFile = size, AllocationSize = allocation };
            all.InternalInformation.IndexNumber = (long)item;
            all.NameInformation.FileName = "\\" + (item == Entry.Video ? ClipPath : item == Entry.Clips ? Folder : "");
            all.AccessInformation.AccessFlags = (AccessMask)(FileAccessMask.FILE_READ_DATA |
                FileAccessMask.FILE_READ_ATTRIBUTES | FileAccessMask.FILE_READ_EA |
                FileAccessMask.READ_CONTROL | FileAccessMask.SYNCHRONIZE);
            result = kind switch
            {
                Info.FileAllInformation => all,
                Info.FileBasicInformation => all.BasicInformation,
                Info.FileStandardInformation => all.StandardInformation,
                Info.FileInternalInformation => all.InternalInformation,
                Info.FileEaInformation => all.EaInformation,
                Info.FileAccessInformation => all.AccessInformation,
                Info.FilePositionInformation => all.PositionInformation,
                Info.FileModeInformation => all.ModeInformation,
                Info.FileAlignmentInformation => all.AlignmentInformation,
                Info.FileNameInformation => all.NameInformation,
                Info.FileAttributeTagInformation => new FileAttributeTagInformation { FileAttributes = attrs },
                _ => null
            };
            return result == null ? STATUS_INVALID_INFO_CLASS : STATUS_SUCCESS;
        }

        public NTStatus GetFileSystemInformation(out FileSystemInformation result, FsInfo kind)
        {
            result = kind switch
            {
                FsInfo.FileFsAttributeInformation => new FileFsAttributeInformation {
                    FileSystemName = "Media", MaximumComponentNameLength = 255,
                    FileSystemAttributes = FileSystemAttributes.ReadOnlyVolume |
                        FileSystemAttributes.CasePreservedNames | FileSystemAttributes.UnicodeOnDisk },
                FsInfo.FileFsVolumeInformation => new FileFsVolumeInformation {
                    VolumeLabel = "Media", VolumeCreationTime = Stamp, VolumeSerialNumber = 1 },
                FsInfo.FileFsDeviceInformation => new FileFsDeviceInformation {
                    DeviceType = DeviceType.Disk, Characteristics = DeviceCharacteristics.ReadOnlyDevice },
                FsInfo.FileFsSizeInformation => new FileFsSizeInformation {
                    TotalAllocationUnits = Allocation(Entry.Video) / 4096, SectorsPerAllocationUnit = 8, BytesPerSector = 512 },
                FsInfo.FileFsFullSizeInformation => new FileFsFullSizeInformation {
                    TotalAllocationUnits = Allocation(Entry.Video) / 4096, SectorsPerAllocationUnit = 8, BytesPerSector = 512 },
                _ => null
            };
            return result == null ? STATUS_INVALID_INFO_CLASS : STATUS_SUCCESS;
        }

        public NTStatus WriteFile(out int written, object handle, long offset, byte[] data)
        { written = 0; return STATUS_ACCESS_DENIED; }
        public NTStatus SetFileInformation(object handle, FileInformation info) => STATUS_ACCESS_DENIED;
        public NTStatus SetFileSystemInformation(FileSystemInformation info) => STATUS_ACCESS_DENIED;
        public NTStatus SetSecurityInformation(object handle, SecurityInformation info, SecurityDescriptor sd)
            => STATUS_ACCESS_DENIED;
        public NTStatus GetSecurityInformation(out SecurityDescriptor sd, object handle, SecurityInformation info)
        { sd = null; return STATUS_NOT_SUPPORTED; }
        public NTStatus FlushFileBuffers(object handle) => STATUS_ACCESS_DENIED;
        public NTStatus LockFile(object handle, long offset, long length, bool exclusive) => STATUS_NOT_SUPPORTED;
        public NTStatus UnlockFile(object handle, long offset, long length) => STATUS_NOT_SUPPORTED;
        public NTStatus NotifyChange(out object request, object handle, NotifyChangeFilter filter,
            bool subtree, int size, OnNotifyChangeCompleted callback, object context)
        { request = null; return STATUS_NOT_SUPPORTED; }
        public NTStatus Cancel(object request) => STATUS_NOT_SUPPORTED;
        public NTStatus DeviceIOControl(object handle, uint code, byte[] input, out byte[] output, int max)
        { output = Array.Empty<byte>(); return STATUS_NOT_SUPPORTED; }
    }
}
