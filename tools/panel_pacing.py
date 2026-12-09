"""Inspect SurfaceFlinger FrameTracer timestamps in an extracted Duo pacing trace.

First run with --list. Inspect the layer's physical output and visible region in
Winscope across remaps, then select one verified layer and motion interval.
Input and trace packets must use CLOCK_MONOTONIC. Only recorded PRESENT_FENCE
events are counted. No pixels are read; duplicate signals represent one instant.
"""
import argparse
from collections import Counter
from math import ceil
from pathlib import Path
from statistics import median


def varint(buf, pos):
    value = 0
    for shift in range(0, 64, 7):
        if pos >= len(buf):
            raise ValueError("truncated protobuf integer")
        byte = buf[pos]
        pos += 1
        if shift == 63 and byte > 1:
            raise ValueError("invalid protobuf integer")
        value |= (byte & 127) << shift
        if byte < 128:
            return value, pos
    raise ValueError("unterminated protobuf integer")


def fields(buf):
    pos = 0
    while pos < len(buf):
        tag, pos = varint(buf, pos)
        wire = tag & 7
        if not tag >> 3:
            raise ValueError("invalid field number")
        if wire == 0:
            value, pos = varint(buf, pos)
        elif wire in (1, 2, 5):
            if wire == 2:
                size, pos = varint(buf, pos)
            else:
                size = 8 if wire == 1 else 4
            if size > len(buf) - pos:
                raise ValueError("truncated protobuf field")
            value = buf[pos:pos + size]
            pos += size
        else:
            raise ValueError("unsupported wire type")
        yield tag >> 3, value


def presents(data):
    for field, payload in fields(data):
        if field != 1 or isinstance(payload, int):
            continue
        packet = dict(fields(payload))
        if 50 in packet:
            raise ValueError("compressed packets: expand with Perfetto traceconv before analysis")
        if 57 not in packet:
            continue
        event = dict(fields(packet[57])).get(1)
        if event is None:
            continue
        frame = dict(fields(event))
        if frame.get(2) != 8:
            continue
        # FrameTracer emits absolute monotonic timestamps for PRESENT_FENCE.
        if packet.get(58) != 3:
            raise ValueError("present events use an unsupported clock; normalize via Trace Processor")
        name = bytes(frame.get(3, b"")).decode(errors="replace")
        stamp = packet.get(8)
        if name and isinstance(stamp, int) and 0 < stamp < 2**63-1:
            yield name, stamp


def summarize(times, start):
    stamps = sorted(set(times))
    if not stamps:
        return "Unmeasured: no matching present events."
    report = f"{len(stamps)} observed glass presents; hinge callback to first observed {(stamps[0]-start)/1e6:.2f} ms"
    if len(stamps) < 2:
        return report + "; intervals unmeasured"
    gaps = sorted((b-a)/1e6 for a,b in zip(stamps,stamps[1:]))
    rate = len(gaps) * 1e9 / (stamps[-1] - stamps[0])
    return (report + f"; median {median(gaps):.2f} ms; p95 {gaps[ceil(.95*len(gaps))-1]:.2f} ms"
            + f"; gaps >=50 ms {sum(g>=50 for g in gaps)}; longest {max(gaps):.2f} ms"
            + f"; observed {rate:.1f}/s; gaps >=12.50 ms (1.5 periods at 120 Hz) {sum(g>=12.5 for g in gaps)}/{len(gaps)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path)
    choice = parser.add_mutually_exclusive_group(required=True)
    choice.add_argument("--list", action="store_true", help="list exact layer names with observed presents")
    choice.add_argument("--layer", help="exact name verified on the intended physical output for this entire interval")
    parser.add_argument("--start-ns", type=int, help="monotonic timestamp of first movement from panel-events.tsv")
    parser.add_argument("--end-ns", type=int, help="monotonic timestamp of leg/verified routing interval end")
    args = parser.parse_args()
    if args.layer and (args.start_ns is None or args.end_ns is None or not 0 < args.start_ns < args.end_ns):
        parser.error("--layer requires a positive motion interval")
    names = Counter()
    times = []
    try:
        data = memoryview(args.trace.read_bytes())
        for name, stamp in presents(data):
            if args.list:
                names[name] += 1
            elif name == args.layer and args.start_ns <= stamp <= args.end_ns:
                times.append(stamp)
    except (ValueError, OSError) as error:
        parser.exit(1, f"Cannot measure trace: {error}\n")
    if args.list:
        print("\n".join(f"{count}\t{name}" for name, count in sorted(names.items())) or "No named present events.")
    else:
        print(summarize(times, args.start_ns))
        print("Observed events only. Verify trace coverage and the visible physical route in Winscope.")


if __name__ == "__main__":
    main()
