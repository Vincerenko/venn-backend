package ca.venn.velocity.io;

import ca.venn.velocity.model.LoadResponse;

enum LineOutcome {
    ACCEPTED,
    DECLINED,
    DUPLICATE,
    INVALID,
    BLANK;

    static LineOutcome of(LoadResponse response) {
        return response.accepted() ? ACCEPTED : DECLINED;
    }
}
