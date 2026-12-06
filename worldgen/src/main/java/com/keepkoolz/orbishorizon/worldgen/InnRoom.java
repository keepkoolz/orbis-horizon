package com.keepkoolz.orbishorizon.worldgen;

import org.joml.Vector3i;

import java.util.List;

/** A room of an inn in the paste frame: its box, the cells of its door, the cell and rotation of its sign and the cell of its guest. */
record InnRoom(Vector3i min, Vector3i max, List<Vector3i> door, Vector3i sign, int signRotation, Vector3i guest) {
}
