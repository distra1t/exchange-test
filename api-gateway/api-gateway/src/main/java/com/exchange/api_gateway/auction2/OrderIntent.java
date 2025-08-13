package com.exchange.api_gateway.auction2;

import java.math.BigDecimal;

public record OrderIntent(
	Type type,
	Side side,
	BigDecimal price,
	BigDecimal quantity,
	Source source
) {
	public enum Type { MAKER, TAKER, CANCEL }
	public enum Side { BUY, SELL }
	public enum Source { UI, SIM }
}


