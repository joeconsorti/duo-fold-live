import unittest
from panel_pacing import presents, summarize


def varint(n):
    result = bytearray()
    while n >= 128:
        result.append(n % 128 + 128)
        n //= 128
    result.append(n)
    return bytes(result)


def packet(stamp, kind, layer, clock=3):
    def value(k,v): return varint(k*8)+varint(v)
    def nested(k,b): return varint(k*8+2)+varint(len(b))+b
    event = value(2,kind)+nested(3,layer.encode())
    return nested(1,value(8,stamp)+value(58,clock)+nested(57,nested(1,event)))


class PacingTest(unittest.TestCase):
    def test_only_recorded_presents_count(self):
        data = packet(20,5,"inner") + packet(30,8,"cover") + packet(31,8,"inner")
        self.assertEqual(list(presents(memoryview(data))), [("cover",30),("inner",31)])

    def test_120hz_target_uses_observed_deduplicated_intervals(self):
        stamps = [1, 8_333_334, 20_833_333, 33_333_333, 50_000_001, 50_000_001]
        self.assertIn("observed 80.0/s; gaps >=12.50 ms (1.5 periods at 120 Hz) 2/4", summarize(stamps, 0))

    def test_clock_and_truncation(self):
        with self.assertRaises(ValueError):
            list(presents(memoryview(packet(30,8,"inner",clock=6))))
        with self.assertRaises(ValueError):
            list(presents(memoryview(packet(30,8,"inner")[:-2])))

    def test_coalesced_and_out_of_order(self):
        row = summarize([68_000_000,18_000_000,18_000_000,10_000_000],0)
        self.assertIn("3 observed",row)
        self.assertIn("median 29.00 ms; p95 50.00 ms; gaps >=50 ms 1",row)
        self.assertIn("Unmeasured",summarize([],0))


if __name__ == "__main__":
    unittest.main()
