/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.molang;

import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Members stored at fixed indices, for {@link MoLangEngine.SlottedMembers}. A {@link Registry} gives each member
 * name one index for the whole process, so compiled expressions resolve a name once and then read an array.
 * Storage is paged: an instance allocates only the pages of the indices it uses, which keeps short-lived owners
 * such as particles small even when many packs have registered names. The first page also sits in fields, so hosts
 * that register their per-frame names first, such as particle clocks, write them without walking the page table.
 */
public final class MoLangSlots {

    private static final int PAGE_BITS = 4;
    private static final int PAGE_SIZE = 1 << PAGE_BITS;
    private static final int PAGE_MASK = PAGE_SIZE - 1;
    private static final float[][] NO_NUMBERS = new float[0][];
    private static final Value[][] NO_VALUES = new Value[0][];
    /** Marks a slot whose member is the float in its number page, so numbers are stored without boxing. */
    private static final Value NUMBER = (ObjectValue) ignored -> null;
    private float[][] numbers = NO_NUMBERS;
    private Value[][] values = NO_VALUES;
    // The first page, also held in the page table. A particle touches its state once per frame, and each array
    // on the way to a slot is another cache miss.
    private float[] firstNumbers;
    private Value[] firstValues;

    private Value member(final int slot) {
        if (slot < PAGE_SIZE) {
            final Value[] first = this.firstValues;
            return first == null ? null : first[slot];
        }
        final int page = slot >>> PAGE_BITS;
        final Value[][] values = this.values;
        if (page >= values.length) {
            return null;
        }
        final Value[] members = values[page];
        return members == null ? null : members[slot & PAGE_MASK];
    }

    /** Whether the slot holds a member. */
    public boolean has(final int slot) {
        return this.member(slot) != null;
    }

    /** The member's number as {@link Value#getAsNumber()} reads it, or zero for an empty slot. */
    public float number(final int slot) {
        final Value member = this.member(slot);
        if (member == NUMBER) {
            return this.storedNumber(slot);
        }
        return member == null ? 0F : member.getAsNumber();
    }

    /** The member's {@link Value#getAsBoolean()}, or false for an empty slot. */
    public boolean test(final int slot) {
        final Value member = this.member(slot);
        if (member == NUMBER) {
            return this.storedNumber(slot) != 0F;
        }
        return member != null && member.getAsBoolean();
    }

    /** The member, or {@code null} for an empty slot. */
    public Value value(final int slot) {
        final Value member = this.member(slot);
        if (member == NUMBER) {
            return NumberValue.of(this.storedNumber(slot));
        }
        return member;
    }

    private float storedNumber(final int slot) {
        return slot < PAGE_SIZE ? this.firstNumbers[slot] : this.numbers[slot >>> PAGE_BITS][slot & PAGE_MASK];
    }

    public void set(final int slot, final float number) {
        if (slot < PAGE_SIZE) {
            Value[] members = this.firstValues;
            if (members == null) {
                this.page(slot);
                members = this.firstValues;
            }
            this.firstNumbers[slot] = number;
            if (members[slot] != NUMBER) {
                members[slot] = NUMBER;
            }
            return;
        }
        final int page = this.page(slot);
        this.numbers[page][slot & PAGE_MASK] = number;
        // Hosts rewrite the same numbers every frame, and an unchanged reference needs no store or GC barrier.
        final Value[] members = this.values[page];
        if (members[slot & PAGE_MASK] != NUMBER) {
            members[slot & PAGE_MASK] = NUMBER;
        }
    }

    /** Stores a member, or empties the slot for {@code null}. Numbers keep their float without the box. */
    public void set(final int slot, final Value value) {
        if (value instanceof NumberValue number) {
            this.set(slot, number.value());
        } else if (value != null) {
            // Growing the page table replaces the array, so the page is resolved before the table is read.
            final int page = this.page(slot);
            this.values[page][slot & PAGE_MASK] = value;
        } else if (this.has(slot)) {
            this.values[slot >>> PAGE_BITS][slot & PAGE_MASK] = null;
        }
    }

    /** Copies the members of another storage over this one, keeping members the source does not hold. */
    public void putAll(final MoLangSlots source, final UnaryOperator<Value> copy) {
        for (int page = 0; page < source.values.length; page++) {
            final Value[] members = source.values[page];
            if (members == null) {
                continue;
            }
            for (int index = 0; index < PAGE_SIZE; index++) {
                final Value member = members[index];
                final int slot = page << PAGE_BITS | index;
                if (member == NUMBER) {
                    this.set(slot, source.numbers[page][index]);
                } else if (member != null) {
                    this.set(slot, copy.apply(member));
                }
            }
        }
    }

    private int page(final int slot) {
        final int page = slot >>> PAGE_BITS;
        if (page >= this.values.length) {
            final int length = Math.max(page + 1, this.values.length * 2);
            this.values = Arrays.copyOf(this.values, length);
            this.numbers = Arrays.copyOf(this.numbers, length);
        }
        if (this.values[page] == null) {
            this.values[page] = new Value[PAGE_SIZE];
            this.numbers[page] = new float[PAGE_SIZE];
            if (page == 0) {
                this.firstValues = this.values[0];
                this.firstNumbers = this.numbers[0];
            }
        }
        return page;
    }

    /** Process-wide indices for member keys. Indices are never reused, so compiled code may keep them. */
    public static final class Registry<K> {

        private final Map<K, Integer> indices = new ConcurrentHashMap<>();
        private final int limit;

        /** A registry that stops assigning indices after {@code limit} keys, so untrusted names cannot grow it. */
        public Registry(final int limit) {
            this.limit = limit;
        }

        /** The key's index, assigning the next one for a new key, or -1 once the registry is full. */
        public int index(final K key) {
            final Integer known = this.indices.get(key);
            if (known != null) {
                return known;
            }
            synchronized (this) {
                final Integer existing = this.indices.get(key);
                if (existing != null) {
                    return existing;
                }
                // Keys are never removed, so the size under the lock is the next free index.
                final int index = this.indices.size();
                if (index >= this.limit) {
                    return -1;
                }
                this.indices.put(key, index);
                return index;
            }
        }

        /** The key's index, or -1 when the key has none. */
        public int find(final K key) {
            final Integer known = this.indices.get(key);
            return known == null ? -1 : known;
        }

    }

}
