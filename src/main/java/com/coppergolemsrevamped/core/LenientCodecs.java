package com.coppergolemsrevamped.core;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;

/**
 * {@link GolemData#tolerant}'s implementation, in its own class so that {@link StoragePlanData} (nested in GolemData's
 * codec) can use it in its static initialiser without a class-initialisation cycle with GolemData.
 */
final class LenientCodecs {
	private LenientCodecs() {}

	/**
	 * {@code codec} that never fails to decode: on an error it keeps what could be read (the partial result, e.g. the
	 * good entries of a map) or falls back to {@code fallback}, and logs a warning naming {@code what}. Encoding is
	 * unchanged.
	 */
	public static <A> Codec<A> tolerant(Codec<A> codec, A fallback, String what) {
		return new Codec<>() {
			@Override
			public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
				DataResult<Pair<A, T>> r = codec.decode(ops, input);
				if (r.isSuccess()) return r;
				A kept = r.resultOrPartial().map(Pair::getFirst).orElse(fallback);
				CopperGolemsRevamped.LOGGER.warn("Golem {} could not be read fully ({}), kept a partial or default value",
					what, r.error().map(e -> e.message()).orElse("?"));
				return DataResult.success(Pair.of(kept, input));
			}

			@Override
			public <T> DataResult<T> encode(A value, DynamicOps<T> ops, T prefix) {
				return codec.encode(value, ops, prefix);
			}
		};
	}

}
