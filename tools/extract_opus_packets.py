#!/usr/bin/env python3
"""Extract raw Opus audio packets from an Ogg/Opus file.

Reads the Ogg container, skips the two mandatory header packets
(OpusHead and OpusTags), and writes all audio packets to a binary
file in a simple length-prefixed format:

    [4-byte big-endian uint32 packet_length][packet_bytes] ...

This format is trivially readable in Java with DataInputStream.readInt()
followed by DataInputStream.readNBytes(len).

Usage:
    python3 extract_opus_packets.py <input.ogg> <output.opus_packets>
"""

import struct
import sys


def _iter_ogg_pages(path):
    """Yield (header_type, segment_table, page_data) for every Ogg page."""
    with open(path, "rb") as f:
        while True:
            magic = f.read(4)
            if not magic:
                return
            if magic != b"OggS":
                raise ValueError(f"Expected OggS capture pattern, got {magic!r}")
            version = struct.unpack("B", f.read(1))[0]
            if version != 0:
                raise ValueError(f"Unexpected Ogg version: {version}")
            header_type = struct.unpack("B", f.read(1))[0]
            f.read(8)  # granule position  (not needed for extraction)
            f.read(4)  # bitstream serial  (not needed for extraction)
            f.read(4)  # page sequence no  (not needed for extraction)
            f.read(4)  # CRC checksum      (not needed for extraction)
            n_segments = struct.unpack("B", f.read(1))[0]
            segment_table = struct.unpack(f"{n_segments}B", f.read(n_segments))
            page_data = f.read(sum(segment_table))
            yield header_type, segment_table, page_data


def extract_audio_packets(ogg_path):
    """Yield raw Opus audio packet bytes, skipping the 2 header packets."""
    header_packets_remaining = 2  # OpusHead + OpusTags
    packet_buf = bytearray()

    for _header_type, segment_table, page_data in _iter_ogg_pages(ogg_path):
        offset = 0
        for seg_len in segment_table:
            packet_buf.extend(page_data[offset : offset + seg_len])
            offset += seg_len
            if seg_len < 255:
                # End of packet: lacing value < 255 terminates the current packet.
                if header_packets_remaining > 0:
                    header_packets_remaining -= 1
                else:
                    yield bytes(packet_buf)
                packet_buf = bytearray()

    # A well-formed Ogg/Opus stream always ends on a complete packet boundary,
    # but guard against truncated files.
    if packet_buf and header_packets_remaining == 0:
        yield bytes(packet_buf)


def main():
    if len(sys.argv) != 3:
        print(
            f"Usage: {sys.argv[0]} <input.ogg> <output.opus_packets>",
            file=sys.stderr,
        )
        sys.exit(1)

    in_path = sys.argv[1]
    out_path = sys.argv[2]

    packets = list(extract_audio_packets(in_path))
    with open(out_path, "wb") as f:
        for pkt in packets:
            f.write(struct.pack(">I", len(pkt)))
            f.write(pkt)

    print(f"Extracted {len(packets)} Opus audio packets → {out_path}")


if __name__ == "__main__":
    main()
