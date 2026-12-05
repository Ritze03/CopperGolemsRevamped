package com.coppergolemsrevamped.core;

/** Chest Sorter role (see superdoc/features/sorter-teams.md): a leader owns its hall, a supporter helps the leader that uses the same input chest. */
public enum SorterRole {
	LEADER("leader"), SUPPORTER("supporter");

	public final String id;

	SorterRole(String id) {
		this.id = id;
	}

	public static SorterRole parse(String id) {
		return SUPPORTER.id.equals(id) ? SUPPORTER : LEADER;
	}
}
